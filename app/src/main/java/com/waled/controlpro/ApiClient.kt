package com.waled.controlpro

import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object ApiClient {
    const val BASE_URL = "https://waled-control-pro.onrender.com"

    fun activateDevice(licenseKey: String, deviceId: String): Pair<Int, String> {
        val body = JSONObject().apply {
            put("license_key", licenseKey)
            put("device_id", deviceId)
            put("consent_granted", true)
        }
        return post("/activate", body)
    }

    fun sendReport(
        deviceId: String,
        model: String,
        androidVersion: String,
        battery: Int,
        adminActive: Boolean
    ): Pair<Int, String> {
        val body = JSONObject().apply {
            put("device_id", deviceId)
            put("model", model)
            put("android_version", androidVersion)
            put("ip_address", "")
            put("battery", battery)
            put("device_admin_active", adminActive)
        }
        return post("/report", body)
    }

    private fun post(path: String, payload: JSONObject): Pair<Int, String> {
        val conn = (URL("$BASE_URL$path").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 45000
            readTimeout = 45000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payload.toString())
            writer.flush()
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        return code to text
    }
}
