package com.example.librarysync.data

import java.io.DataInputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ubisoft's achievement service over the launcher's demux socket.
 *
 * The service is a TLS socket carrying length-prefixed protobuf messages, not HTTP. The flow is the
 * one Ubisoft's own launcher uses and the open source Connect clients document: open a connection
 * named ach_frontend, authenticate it with the account's ticket, then read the achievements for a
 * product id on platform PC. The answer holds achievement ids and unlock timestamps only.
 *
 * Every failure returns an empty map: achievements are the one optional part of the Ubisoft card,
 * and nothing here may break the library, playtime or avatar.
 */
actual suspend fun fetchUbisoftUnlockedAchievements(
    ticket: String,
    userId: String,
    productIds: List<String>,
): UbisoftAchievementRead = withContext(Dispatchers.IO) {
    if (ticket.isBlank() || userId.isBlank() || productIds.isEmpty()) {
        return@withContext UbisoftAchievementRead(steps = "no session")
    }
    var steps = "start"
    var socket: SSLSocket? = null
    try {
        socket = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket() as SSLSocket
        socket.connect(InetSocketAddress(HOST, PORT), CONNECT_TIMEOUT_MS)
        socket.soTimeout = READ_TIMEOUT_MS
        socket.startHandshake()
        steps = "tls ok"
        val input = DataInputStream(socket.inputStream)
        val output: OutputStream = socket.outputStream

        var requestId = 1
        // 0. Version handshake. Probed against the live service: an authenticate sent first is
        // answered by the service closing the socket, with no error and no reply. The patch-info
        // request answers the protocol version it wants, and pushing that version back makes the
        // next request answerable. The version is taken from the server, so it cannot go stale.
        val patchReq = ProtoWriter()
            .uint(1, requestId.toLong())
            .message(5, ProtoWriter().string(1, PATCH_TRACK).uint(2, 0))
            .toByteArray()
        requestId++
        val patchRsp = request(output, input, patchReq, expectPush = false)
            ?: return@withContext UbisoftAchievementRead(steps = steps + ", patch no answer")
        val version = readPatchVersion(patchRsp)
            ?: return@withContext UbisoftAchievementRead(steps = steps + ", patch refused")
        output.write(frame(ProtoWriter().message(2, ProtoWriter().uint(1, version.toLong())).toByteArray()))
        output.flush()
        steps = "patch " + version

        // 1. Authenticate the socket itself. The service closes the connection without this.
        val socketAuth = ProtoWriter()
            .uint(1, requestId.toLong())
            .message(
                2,
                ProtoWriter()
                    .message(1, ProtoWriter().string(3, ticket))
                    .string(2, "uplay_pc")
                    .uint(4, 0),
            )
            .toByteArray()
        requestId++
        val socketAuthRsp = request(output, input, socketAuth, expectPush = false)
            ?: return@withContext UbisoftAchievementRead(steps = steps + ", auth no answer")
        if (!authenticated(socketAuthRsp)) {
            return@withContext UbisoftAchievementRead(steps = steps + ", auth refused")
        }
        steps += ", authed"

        // 2. Open the achievement connection.
        val openReq = ProtoWriter()
            .uint(1, requestId.toLong())
            .message(3, ProtoWriter().string(2, SERVICE_NAME))
            .toByteArray()
        requestId++
        val openRsp = request(output, input, openReq, expectPush = false)
            ?: return@withContext UbisoftAchievementRead(steps = steps + ", open no answer")
        val connectionId = readConnectionId(openRsp)
            ?: return@withContext UbisoftAchievementRead(steps = steps + ", open refused")
        steps += ", connection " + connectionId

        // 3. Authenticate that connection with the account ticket.
        val authReq = ProtoWriter()
            .uint(1, requestId.toLong())
            .message(2, ProtoWriter().string(1, ticket))
            .toByteArray()
        requestId++
        val authRsp = request(output, input, authReq, expectPush = true, connectionId = connectionId)
            ?: return@withContext UbisoftAchievementRead(steps = steps + ", service auth no answer")
        if (!authenticated(authRsp)) {
            return@withContext UbisoftAchievementRead(steps = steps + ", service auth refused")
        }
        steps += ", service authed"

        // 4. The ownership service names each product's achievements sync id. The achievement
        // service asked by product id or by space id answers an empty list with no error, so this
        // is the only id it will answer for.
        val syncIds = mutableMapOf<String, String>()
        var ownershipNote = "ownership not read"
        run {
            val openReq = ProtoWriter()
                .uint(1, requestId.toLong())
                .message(3, ProtoWriter().string(2, OWNERSHIP_SERVICE))
                .toByteArray()
            requestId++
            val openRsp = request(output, input, openReq, expectPush = false)
            val ownershipConnection = openRsp?.let { readConnectionId(it) }
            if (ownershipConnection == null) {
                ownershipNote = "ownership refused"
            } else {
                val ownershipAuth = ProtoWriter()
                    .uint(1, requestId.toLong())
                    .message(2, ProtoWriter().string(1, ticket))
                    .toByteArray()
                requestId++
                request(output, input, ownershipAuth, expectPush = true, connectionId = ownershipConnection)
                val initReq = ProtoWriter()
                    .uint(1, requestId.toLong())
                    .message(3, ProtoWriter().uint(3, 1))
                    .toByteArray()
                requestId++
                val initRsp = request(output, input, initReq, expectPush = true, connectionId = ownershipConnection)
                if (initRsp == null) {
                    ownershipNote = "ownership no answer"
                } else {
                    syncIds.putAll(readSyncIds(initRsp))
                    ownershipNote = "sync ids " + syncIds.size
                }
            }
        }
        steps += ", " + ownershipNote

        // 5. Ask per product, by its sync id when the ownership service named one.
        val counts = mutableMapOf<String, Int>()
        for (productId in productIds.take(MAX_PRODUCTS)) {
            val askId = syncIds[productId] ?: productId
            val req = ProtoWriter()
                .uint(1, requestId.toLong())
                .message(
                    3,
                    ProtoWriter()
                        .string(1, userId)
                        .message(2, ProtoWriter().string(1, askId).string(2, "PC")),
                )
                .toByteArray()
            requestId++
            // One silent product means the service is done answering: stop instead of paying the
            // read timeout for every remaining game.
            val rsp = request(output, input, req, expectPush = true, connectionId = connectionId) ?: break
            counts[productId] = countUnlocked(rsp)
        }
        UbisoftAchievementRead(counts = counts, steps = steps + ", read " + counts.size)
    } catch (throwable: Throwable) {
        UbisoftAchievementRead(steps = steps + ", error " + (throwable::class.simpleName ?: "unknown"))
    } finally {
        runCatching { socket?.close() }
    }
}

private const val HOST = "dmx.upc.ubisoft.com"
private const val PORT = 443
private const val SERVICE_NAME = "ach_frontend"
private const val OWNERSHIP_SERVICE = "ownership_service"
private const val PATCH_TRACK = "DEFAULT"
private const val CONNECT_TIMEOUT_MS = 8000
private const val READ_TIMEOUT_MS = 10000

/** Sends one service request and returns the response body, or null when the socket stays quiet. */
private fun request(
    output: OutputStream,
    input: DataInputStream,
    requestBody: ByteArray,
    expectPush: Boolean,
    connectionId: Int = 0,
): ByteArray? {
    val upstream = if (expectPush) {
        ProtoWriter()
            .message(
                2,
                ProtoWriter().message(
                    1,
                    ProtoWriter()
                        .uint(1, connectionId.toLong())
                        .bytes(2, frame(requestBody)),
                ),
            )
            .toByteArray()
    } else {
        ProtoWriter().bytes(1, requestBody).toByteArray()
    }
    output.write(frame(upstream))
    output.flush()
    return readResponse(input, expectPush)
}

private fun readResponse(input: DataInputStream, expectPush: Boolean): ByteArray? {
    repeat(MAX_FRAMES) {
        val length = runCatching { input.readInt() }.getOrNull() ?: return null
        if (length <= 0 || length > MAX_FRAME_BYTES) return null
        val payload = ByteArray(length)
        input.readFully(payload)
        val downstream = ProtoReader(payload).fields()
        if (expectPush) {
            // Downstream.push (2) .data (1) .data (2) carries the service answer, length-prefixed.
            val push = downstream.firstOrNull { it.field == 2 } ?: return@repeat
            val dataMessage = ProtoReader(push.payload as ByteArray).fields().firstOrNull { it.field == 1 }
                ?: return@repeat
            val dataField = ProtoReader(dataMessage.payload as ByteArray).fields().firstOrNull { it.field == 2 }
                ?: return@repeat
            val body = dataField.payload as ByteArray
            if (body.size <= 4) return null
            return body.copyOfRange(4, body.size)
        } else {
            val response = downstream.firstOrNull { it.field == 1 } ?: return@repeat
            return response.payload as ByteArray
        }
    }
    return null
}

private const val MAX_FRAMES = 40
private const val MAX_PRODUCTS = 40
private const val MAX_FRAME_BYTES = 4 * 1024 * 1024

private fun readConnectionId(rspBody: ByteArray): Int? {
    val rsp = ProtoReader(rspBody).fields()
    val openRsp = rsp.firstOrNull { it.field == 3 }?.payload as? ByteArray ?: return null
    val fields = ProtoReader(openRsp).fields()
    val id = fields.firstOrNull { it.field == 1 }?.payload as? Long ?: return null
    val success = fields.firstOrNull { it.field == 2 }?.payload as? Long ?: 0L
    if (success == 0L) return null
    return id.toInt()
}

private fun authenticated(rspBody: ByteArray): Boolean {
    val authRsp = ProtoReader(rspBody).fields().firstOrNull { it.field == 2 }?.payload as? ByteArray
        ?: return false
    val success = ProtoReader(authRsp).fields().firstOrNull { it.field == 1 }?.payload as? Long ?: 0L
    return success == 1L
}

/** The protocol version the service named in GetPatchInfoRsp, or null when it refused. */
private fun readPatchVersion(rspBody: ByteArray): Int? {
    val rsp = ProtoReader(rspBody).fields().firstOrNull { it.field == 5 }?.payload as? ByteArray ?: return null
    val fields = ProtoReader(rsp).fields()
    val success = fields.firstOrNull { it.field == 1 }?.payload as? Long ?: 0L
    if (success == 0L) return null
    return (fields.firstOrNull { it.field == 5 }?.payload as? Long)?.toInt()
}

/**
 * product id -> achievements sync id, out of the ownership service's InitializeRsp. Each owned
 * game carries its configuration block, and the sync id is the `uplay.achievements_sync_id` line
 * in it (for example `ACK` for Assassin's Creed Valhalla).
 */
private fun readSyncIds(rspBody: ByteArray): Map<String, String> {
    val out = mutableMapOf<String, String>()
    val serviceRsp = ProtoReader(rspBody).fields().firstOrNull { it.field == 3 }?.payload as? ByteArray
        ?: return out
    val initialize = ProtoReader(serviceRsp).fields().firstOrNull { it.field == 2 }?.payload as? ByteArray
        ?: return out
    val owned = ProtoReader(initialize).fields().firstOrNull { it.field == 1 }?.payload as? ByteArray
        ?: return out
    for (game in ProtoReader(owned).fields().filter { it.field == 1 }) {
        val body = game.payload as? ByteArray ?: continue
        val fields = ProtoReader(body).fields()
        val productId = (fields.firstOrNull { it.field == 1 }?.payload as? Long)?.toString() ?: continue
        val configuration = (fields.firstOrNull { it.field == 17 }?.payload as? ByteArray)?.decodeToString()
            ?: continue
        val syncId = SYNC_ID_PATTERN.find(configuration)?.groupValues?.getOrNull(1)?.trim()
        if (!syncId.isNullOrBlank()) out[productId] = syncId
    }
    return out
}

private val SYNC_ID_PATTERN = Regex("achievements_sync_id\\s*:\\s*([A-Za-z0-9_-]+)")

/** Counts achievements that carry an unlock timestamp. */
private fun countUnlocked(rspBody: ByteArray): Int {
    val rsp = ProtoReader(rspBody).fields()
    val readRsp = rsp.firstOrNull { it.field == 3 }?.payload as? ByteArray ?: return 0
    val blob = ProtoReader(readRsp).fields().firstOrNull { it.field == 2 }?.payload as? ByteArray ?: return 0
    var unlocked = 0
    for (product in ProtoReader(blob).fields().filter { it.field == 1 }) {
        val productBody = product.payload as? ByteArray ?: continue
        val achievements = ProtoReader(productBody).fields().firstOrNull { it.field == 2 }?.payload as? ByteArray
            ?: continue
        for (achievement in ProtoReader(achievements).fields().filter { it.field == 1 }) {
            val body = achievement.payload as? ByteArray ?: continue
            val timestamp = ProtoReader(body).fields().firstOrNull { it.field == 2 }?.payload as? Long ?: 0L
            if (timestamp > 0L) unlocked++
        }
    }
    return unlocked
}
