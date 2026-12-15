package com.singboxtv.app.network

import android.content.Context
import android.os.Build
import android.util.Base64
import android.util.Log
import com.singboxtv.app.model.AppConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.json.JSONObject

/**
 * Регистрация ключа для Cloudflare WARP (WireGuard).
 *
 * Контракт API совпадает с актуальным wgcf (api.cloudflareclient.com):
 * POST /v0a5641/reg, User-Agent официального Android-клиента 1.1.1.1,
 * поля key_type=curve25519 / tunnel_type=wireguard.
 */
class WarpClient(private val context: Context) {

    companion object {
        private const val TAG = "WarpClient"
        private const val REGISTRATION_URL =
            "https://api.cloudflareclient.com/v0a5641/reg"
        private const val USER_AGENT = "1.1.1.1/6.38.9-5641 (Android 16.0.0)"
        private const val CF_CLIENT_VERSION = "a-6.38.9-5641"
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    data class RegistrationResult(
        val devicePrivateKey: String,
        val devicePublicKey: String,
        val serverPublicKey: String,
        val serverEndpoint: String,
        val serverPort: Int,
        val license: String,
        val token: String,
        val addressV4: String = "",
        val addressV6: String = ""
    )

    fun register(): RegistrationResult {
        Log.d(TAG, "Starting WARP registration...")

        // 1. Генерируем X25519 ключевую пару вручную (Curve25519 по RFC 7748
        //    на BigInteger): JCA-провайдер на ARM32 ТВ-приставках может
        //    отсутствовать или надолго зависать при генерации ключа.
        //    WireGuard/API ждут сырые 32 байта ключа (base64 длиной 44 символа).
        val rawPriv = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val privBytes = Curve25519.clamp(rawPriv)
        val pubBytes = Curve25519.publicKey(privBytes)
        val devicePrivateKey = Base64.encodeToString(privBytes, Base64.NO_WRAP)
        val devicePublicKey = Base64.encodeToString(pubBytes, Base64.NO_WRAP)
        Log.d(TAG, "Generated X25519 keypair (raw 32-byte keys)")

        // 2. Формируем запрос регистрации (поля по актуальному wgcf).
        val tos = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        val body = JSONObject()
        body.put("fcm_token", "")
        body.put("install_id", "")
        body.put("key", devicePublicKey)
        body.put("locale", "en_US")
        body.put("model", Build.MODEL ?: "")
        body.put("tos", tos)
        body.put("serial_number", "")
        body.put("os_version", "16.0.0")
        body.put("key_type", "curve25519")
        body.put("tunnel_type", "wireguard")

        val request = Request.Builder()
            .url(REGISTRATION_URL)
            .post(RequestBody.create(null, body.toString()))
            .header("Content-Type", "application/json; charset=UTF-8")
            .header("User-Agent", USER_AGENT)
            .header("CF-Client-Version", CF_CLIENT_VERSION)
            .build()

        Log.d(TAG, "Sending registration request...")
        Log.d(TAG, "Request body: ${body.toString()}")

        // 3. Выполняем запрос.
        val response: Response = httpClient.newCall(request).execute()
        val responseBody = response.body?.string() ?: ""
        Log.d(TAG, "Registration response code: ${response.code}")
        Log.d(TAG, "Registration response: $responseBody")

        if (!response.isSuccessful) {
            Log.e(TAG, "WARP registration HTTP ${response.code}: $responseBody")
            throw Exception("WARP registration HTTP ${response.code}: $responseBody")
        }

        // 4. Парсим ответ (схема v0a5641 + fallback на старую схему endpoint_ips).
        //    config.peers[0].public_key
        //    config.peers[0].endpoint.{host,v4,v6,ports[]}  (новая схема)
        //    config.peers[0].endpoint_ips[0] + port          (выборка fallback)
        //    config.interface.private_key в ответе НЕТ — всегда используем свой ключ.
        val json = JSONObject(responseBody)
        val config = json.optJSONObject("config")
        val peers = config?.optJSONArray("peers")
        val peer = if (peers != null && peers.length() > 0) peers.optJSONObject(0) else null

        val serverPublicKey = peer?.optString("public_key", "") ?: ""
        var serverEndpoint = ""
        var serverPort = 2408

        val endpointObj = peer?.optJSONObject("endpoint")
        if (endpointObj != null) {
            var host = endpointObj.optString("host", "")
            if (host.isEmpty()) host = endpointObj.optString("v4", "")
            if (host.isEmpty()) host = endpointObj.optString("v6", "")
            // host может быть вида "IP:port" или "[IPv6]:port" — отделяем порт, если есть.
            val stripped = stripPort(host)
            serverEndpoint = stripped.first
            serverPort = stripped.second ?: run {
                val ports = endpointObj.optJSONArray("ports")
                if (ports != null && ports.length() > 0) ports.optInt(0, 2408) else 2408
            }
        }
        if (serverEndpoint.isEmpty() && peer != null) {
            // Старая схема: endpoint_ips + отдельный порт.
            val endpointIps = peer.optJSONArray("endpoint_ips")
            if (endpointIps != null && endpointIps.length() > 0) {
                serverEndpoint = endpointIps.optString(0, "")
            }
            serverPort = peer.optInt("port", 2408)
        }

        val account = json.optJSONObject("account")
        val license = account?.optString("license", "") ?: ""
        val regToken = json.optString("token", "")

        // Локальные адреса интерфейса WARP: config.interface.addresses.{v4,v6}
        // (в новых ответах также могут лежать в config.interface.address.*).
        val iface = config?.optJSONObject("interface")
        val ifaceAddresses = iface?.optJSONObject("addresses") ?: iface
        val addressV4 = ifaceAddresses?.optString("v4", "") ?: ""
        val addressV6 = ifaceAddresses?.optString("v6", "") ?: ""

        if (devicePrivateKey.isEmpty() || serverPublicKey.isEmpty()) {
            Log.e(TAG, "WARP registration returned incomplete keys. Response: $responseBody")
            throw Exception("WARP registration returned incomplete keys. Response: $responseBody")
        }

        // 5. Сохраняем в настройки.
        AppConfig.warpPrivateKey = devicePrivateKey
        AppConfig.warpPublicKey = devicePublicKey
        AppConfig.warpServerPublicKey = serverPublicKey
        AppConfig.warpServerEndpoint = serverEndpoint
        AppConfig.warpServerPort = serverPort.toLong()
        AppConfig.warpLicense = license
        AppConfig.warpToken = regToken
        AppConfig.warpAddressV4 = addressV4
        AppConfig.warpAddressV6 = addressV6

        Log.d(TAG, "WARP registration successful. License: $license, Endpoint: $serverEndpoint:$serverPort")

        return RegistrationResult(
            devicePrivateKey = devicePrivateKey,
            devicePublicKey = devicePublicKey,
            serverPublicKey = serverPublicKey,
            serverEndpoint = serverEndpoint,
            serverPort = serverPort,
            license = license,
            token = regToken,
            addressV4 = addressV4,
            addressV6 = addressV6
        )
    }

    /**
     * Если host вида "IP:port" или "[IPv6]:port" — разделяет хост и порт.
     * Иначе возвращает host как есть и null-порт.
     */
    private fun stripPort(host: String): Pair<String, Int?> {
        if (host.isEmpty()) return "" to null
        return if (host.startsWith("[")) {
            val close = host.indexOf(']')
            if (close > 0 && host.length > close + 1 && host[close + 1] == ':') {
                val h = host.substring(1, close)
                val p = host.substring(close + 2).toIntOrNull()
                h to p
            } else {
                host.trim('[', ']') to null
            }
        } else {
            val idx = host.lastIndexOf(':')
            if (idx > 0) {
                val p = host.substring(idx + 1).toIntOrNull()
                if (p != null) {
                    host.substring(0, idx) to p
                } else {
                    host to null
                }
            } else {
                host to null
            }
        }
    }

    fun isRegistered(): Boolean = AppConfig.warpRegistered()
}

/**
 * Минимальная реализация X25519 (RFC 7748) на BigInteger.
 * Отложенная аннотация: используется только для генерации публичного ключа
 * из приватного (скалярное умножение на базовую точку u=9), однократно при
 * регистрации — производительность не критична.
 */
private object Curve25519 {
    private val P: java.math.BigInteger =
        java.math.BigInteger.ONE.shiftLeft(255).subtract(java.math.BigInteger.valueOf(19))
    private val A24: java.math.BigInteger = java.math.BigInteger.valueOf(121665)
    private val MASK255: java.math.BigInteger = java.math.BigInteger.valueOf(255)

    /** WireGuard-клампинг скаляра. */
    fun clamp(k: ByteArray): ByteArray {
        val out = k.copyOf()
        out[0] = (out[0].toInt() and 248).toByte()
        out[31] = ((out[31].toInt() and 127) or 64).toByte()
        return out
    }

    fun publicKey(privateKey: ByteArray): ByteArray {
        val base = ByteArray(32).apply { this[0] = 9 }
        return scalarMult(privateKey, base)
    }

    private fun scalarMult(scalarIn: ByteArray, uIn: ByteArray): ByteArray {
        val k = clamp(scalarIn)
        val x1 = decodeLE(uIn)
        val kInt = decodeLE(k)

        var x2 = java.math.BigInteger.ONE
        var z2 = java.math.BigInteger.ZERO
        var x3 = x1
        var z3 = java.math.BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (kInt.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap == 1) {
                var tmp = x2; x2 = x3; x3 = tmp
                tmp = z2; z2 = z3; z3 = tmp
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)
            x3 = da.add(cb).mod(P).let { it.multiply(it).mod(P) }
            z3 = x1.multiply(da.subtract(cb).mod(P).let { it.multiply(it).mod(P) }).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e)).mod(P)).mod(P)
        }

        if (swap == 1) {
            var tmp = x2; x2 = x3; x3 = tmp
            tmp = z2; z2 = z3; z3 = tmp
        }

        val result = x2.multiply(z2.modPow(P.subtract(java.math.BigInteger.TWO), P)).mod(P)
        return encodeLE(result)
    }

    private fun decodeLE(b: ByteArray): java.math.BigInteger {
        val copy = b.copyOf()
        copy[31] = (copy[31].toInt() and 0x7F).toByte()
        return java.math.BigInteger(1, copy.reversedArray())
    }

    private fun encodeLE(x: java.math.BigInteger): ByteArray {
        var v = x.mod(P)
        val out = ByteArray(32)
        for (i in 0 until 32) {
            out[i] = v.and(MASK255).toInt().toByte()
            v = v.shiftRight(8)
        }
        return out
    }
}
