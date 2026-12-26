package io.github.xhr666.openclashlink.data

import io.github.xhr666.openclashlink.AppLog
import io.github.xhr666.openclashlink.ClashClient
import io.github.xhr666.openclashlink.Profile
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Unified v2 Router Control API client.
 *
 * Security: sends token via `Authorization: Bearer <token>` header so tokens never
 * appear in query strings or uhttpd access logs.
 */
class RouterApiClient(
    baseUrl: String?,
    token: String?
) {
    private val base: String = (baseUrl ?: "").trim().trimEnd('/')
    private val authToken: String = (token ?: "").trim()

    val isConfigured: Boolean
        get() = base.isNotEmpty() && authToken.isNotEmpty()

    private fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    private fun buildUrl(action: String, params: Map<String, String> = emptyMap()): String {
        val sb = StringBuilder(base).append("?action=").append(enc(action))
        for ((k, v) in params) {
            sb.append('&').append(enc(k)).append('=').append(enc(v))
        }
        return sb.toString()
    }

    private fun request(
        method: String,
        action: String,
        params: Map<String, String> = emptyMap(),
        body: String? = null,
        contentType: String = "application/json; charset=utf-8",
        readTimeoutMs: Int = 25_000
    ): JSONObject {
        if (!isConfigured) throw ApiError("路由器控制端未配置", code = "NOT_CONFIGURED", retryable = false)
        val urlStr = buildUrl(action, params)
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 8_000
            readTimeout = readTimeoutMs
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Authorization", "Bearer $authToken")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", contentType)
                val bytes = body.toByteArray(StandardCharsets.UTF_8)
                setFixedLengthStreamingMode(bytes.size)
                outputStream.use { it.write(bytes) }
            }
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = if (stream != null) {
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            } else ""
            AppLog.log("api_v2", "$method $action -> HTTP $code")
            if (code !in 200..299) {
                throw ApiError("HTTP $code: ${text.take(200)}", code = "HTTP_$code")
            }
            return RouterApiParsers.requireOk(text)
        } finally {
            conn.disconnect()
        }
    }

    // ---- Mode & Status ----

    fun statusRaw(): JSONObject = request("GET", "status")
    fun modeGet(): ModeStatus = RouterApiParsers.parseModeStatus(request("GET", "mode_get"))
    fun modeTask(): ModeSwitchTask = RouterApiParsers.parseModeTask(request("GET", "mode_task"))

    fun modeSet(mode: ProxyMode, runMode: String = "enhanced", node: String = ""): ModeSwitchTask {
        val params = linkedMapOf("mode" to mode.wire, "run_mode" to runMode)
        if (node.isNotBlank()) params["node"] = node
        return RouterApiParsers.parseModeTask(request("POST", "mode_set", params = params, body = ""))
    }

    fun modeRollback(): JSONObject = request("POST", "mode_rollback", body = "", readTimeoutMs = 60_000)

    /** Requires explicit user confirmation (`confirm=1`). */
    fun dnsHijackOnConfirmed(): JSONObject =
        request("POST", "dns_hijack_on", params = mapOf("confirm" to "1"), body = "")

    // ---- LeakGuard (Read-only default, Manual 2-step block, Configurable interval) ----

    fun checkNow(): LeakGuardSnapshot = RouterApiParsers.parseLeakGuard(request("GET", "check", readTimeoutMs = 30_000))
    fun lgConfigGet(): LeakGuardConfig = RouterApiParsers.parseLeakGuardConfig(request("GET", "lg_config_get"))

    fun lgConfigSet(
        checkInterval: Int? = null,
        autoCheck: Boolean? = null,
        autoBlock: Boolean? = null,
        graceSeconds: Int? = null,
        allowSeconds: Int? = null
    ): LeakGuardConfig {
        val p = linkedMapOf<String, String>()
        if (checkInterval != null) p["check_interval"] = checkInterval.toString()
        if (autoCheck != null) p["auto_check"] = if (autoCheck) "1" else "0"
        if (autoBlock != null) p["auto_block"] = if (autoBlock) "1" else "0"
        if (graceSeconds != null) p["grace_seconds"] = graceSeconds.toString()
        if (allowSeconds != null) p["allow_seconds"] = allowSeconds.toString()
        return RouterApiParsers.parseLeakGuardConfig(request("POST", "lg_config_set", params = p, body = ""))
    }

    /** Requires explicit user confirmation (`confirm=1`). */
    fun blockManualConfirmed(): JSONObject =
        request("POST", "block", params = mapOf("confirm" to "1"), body = "")

    fun allowUnblock(): JSONObject = request("POST", "allow", body = "")
    fun lgGet(): GuardListState = RouterApiParsers.parseGuardList(request("GET", "lg_get"))

    fun lgSet(allowIps: Collection<String>, blockIps: Collection<String>): JSONObject =
        request("POST", "lg_set", params = mapOf(
            "allow_ips" to allowIps.joinToString(","),
            "block_ips" to blockIps.joinToString(",")
        ), body = "")

    // ---- Multi-Profile Kernel AWG VPS ----

    fun awgProfileList(): List<AwgProfile> = RouterApiParsers.parseAwgProfiles(request("GET", "awg_profile_list"))

    fun awgProfileSave(payload: JSONObject): JSONObject =
        request("POST", "awg_profile_save", body = payload.toString())

    fun awgProfileSelect(id: String): JSONObject =
        request("POST", "awg_profile_select", params = mapOf("id" to id), body = "", readTimeoutMs = 45_000)

    fun awgProfileDelete(id: String): JSONObject =
        request("POST", "awg_profile_delete", params = mapOf("id" to id), body = "")

    fun awgTransportGet(): AwgTransportStatus =
        RouterApiParsers.parseAwgTransportStatus(request("GET", "awg_transport_get"))

    fun awgTransportSet(mode: AwgTransport, payload: JSONObject? = null): AwgTransportStatus =
        RouterApiParsers.parseAwgTransportStatus(
            request(
                "POST",
                "awg_transport_set",
                params = mapOf("mode" to mode.wire),
                body = payload?.toString() ?: "",
                readTimeoutMs = 45_000
            )
        )

    // ---- OpenClash VPS Provider ----

    fun vpsGet(): VpsProviderState = RouterApiParsers.parseVpsProvider(request("GET", "vps_get"))

    fun vpsValidate(yaml: String): JSONObject =
        request("POST", "vps_validate", body = yaml, contentType = "text/yaml; charset=utf-8", readTimeoutMs = 45_000)

    fun vpsSave(yaml: String): VpsProviderState =
        RouterApiParsers.parseVpsProvider(
            request("POST", "vps_save", body = yaml, contentType = "text/yaml; charset=utf-8", readTimeoutMs = 95_000)
        )

    fun vpsRollback(): VpsProviderState =
        RouterApiParsers.parseVpsProvider(request("POST", "vps_rollback", body = "", readTimeoutMs = 95_000))

    // ---- Multi-Source Airport Subscriptions ----

    fun airportList(): AirportListResult = RouterApiParsers.parseAirportList(request("GET", "airport_list"))

    fun airportSave(
        id: String,
        name: String,
        url: String,
        ua: String,
        interval: Int,
        enabled: Boolean,
        aesKey: String = "",
        ageKey: String = "",
        clearAesKey: Boolean = false,
        clearAgeKey: Boolean = false
    ): JSONObject {
        val body = JSONObject().apply {
            if (id.isNotBlank()) put("id", id)
            put("name", name)
            if (url.isNotBlank()) put("url", url)
            put("ua", ua.ifBlank { "ClashMeta/1.19.33; mihomo/1.19.33" })
            put("update_interval", interval)
            put("enabled", enabled)
            if (aesKey.isNotBlank()) put("aes_key", aesKey)
            if (ageKey.isNotBlank()) put("age_key", ageKey)
            if (clearAesKey) put("clear_aes_key", true)
            if (clearAgeKey) put("clear_age_key", true)
        }
        return request("POST", "airport_save", body = body.toString())
    }

    fun airportUpdate(id: String): JSONObject =
        request("POST", "airport_update", params = mapOf("id" to id), body = "", readTimeoutMs = 60_000)

    fun airportToggle(id: String, enabled: Boolean): JSONObject =
        request("POST", "airport_toggle", params = mapOf("id" to id, "enabled" to if (enabled) "1" else "0"), body = "")

    fun airportDelete(id: String): JSONObject =
        request("POST", "airport_delete", params = mapOf("id" to id), body = "")

    fun airportSelect(node: String): JSONObject =
        request("POST", "airport_select", params = mapOf("node" to node), body = "")

    // ---- OpenClash Configs, ACL & Settings ----

    fun configList(): List<RouterConfigItem> = RouterApiParsers.parseConfigList(request("GET", "config_list"))
    fun configUse(name: String): JSONObject = request("POST", "config_use", params = mapOf("name" to name), body = "")

    fun configSave(name: String, yaml: String): JSONObject =
        request("POST", "config_save", params = mapOf("name" to name), body = yaml, contentType = "text/yaml; charset=utf-8", readTimeoutMs = 60_000)

    fun aclGet(): AclState = RouterApiParsers.parseAclState(request("GET", "acl_get"))

    fun aclSet(mode: String, blackIps: Collection<String>, blackMacs: Collection<String>, whiteIps: Collection<String>, whiteMacs: Collection<String>): JSONObject =
        request("POST", "acl_set", params = mapOf(
            "mode" to mode,
            "black_ips" to blackIps.joinToString(","),
            "black_macs" to blackMacs.joinToString(","),
            "white_ips" to whiteIps.joinToString(","),
            "white_macs" to whiteMacs.joinToString(",")
        ), body = "")

    fun setOpenClashOption(key: String, value: String): JSONObject =
        request("POST", "set", params = mapOf("key" to key, "value" to value), body = "")

    // ---- Style B: OpenWrt Mobile Management ----

    fun routerOverview(): RouterOverview = RouterApiParsers.parseRouterOverview(request("GET", "router_overview"))
    fun routerInterfaces(): List<RouterInterface> = RouterApiParsers.parseInterfaces(request("GET", "router_interfaces"))
    fun routerClients(): List<RouterClient> = RouterApiParsers.parseClients(request("GET", "router_clients"))
    fun routerWifi(): List<RouterWifiRadio> = RouterApiParsers.parseWifi(request("GET", "router_wifi"))
    fun routerRouting(): RouterRouting = RouterApiParsers.parseRouting(request("GET", "router_routing"))
    fun routerFirewall(): RouterFirewall = RouterApiParsers.parseFirewall(request("GET", "router_firewall"))
    fun routerDns(): RouterDnsInfo = RouterApiParsers.parseDns(request("GET", "router_dns"))
    fun routerServices(): List<RouterServiceItem> = RouterApiParsers.parseServices(request("GET", "router_services"))
    fun routerLogs(lines: Int = 100, filter: String = ""): String =
        request("GET", "router_logs", params = mapOf("lines" to lines.toString(), "filter" to filter)).optString("content", "")
    fun routerProcesses(): String = request("GET", "router_processes").optString("processes", "")
    fun routerPackages(filter: String = ""): Pair<Int, String> {
        val o = request("GET", "router_packages", params = mapOf("filter" to filter))
        return o.optInt("total", 0) to o.optString("packages", "")
    }
    fun routerBackups(): List<RouterBackupItem> = RouterApiParsers.parseBackups(request("GET", "router_backups"))
    fun routerBackupCreate(): JSONObject = request("POST", "router_backup_create", body = "", readTimeoutMs = 45_000)

    fun routerServiceAction(service: String, op: String): JSONObject =
        request("POST", "router_service_action", params = mapOf("service" to service, "op" to op, "confirm" to "1"), body = "")

    fun routerWifiSet(section: String, enabled: Boolean?, ssid: String?, password: String?): JSONObject {
        val body = JSONObject().apply {
            put("section", section)
            if (enabled != null) put("enabled", enabled)
            if (!ssid.isNullOrBlank()) put("ssid", ssid)
            if (!password.isNullOrBlank()) put("password", password)
        }
        return request("POST", "router_wifi_set", params = mapOf("confirm" to "1"), body = body.toString())
    }

    fun routerRebootConfirmed(): JSONObject =
        request("POST", "router_reboot", params = mapOf("confirm" to "REBOOT"), body = "")

    fun routerSpeedProbe(target: String): SpeedProbeResult =
        RouterApiParsers.parseSpeedProbe(request("GET", "router_speedtest", params = mapOf("target" to target), readTimeoutMs = 25_000))

    fun routerKernelGet(): RouterKernelConfig =
        RouterApiParsers.parseKernelConfig(request("GET", "router_kernel_get"))

    fun routerKernelSet(payload: JSONObject): RouterKernelConfig =
        RouterApiParsers.parseKernelConfig(
            request("POST", "router_kernel_set", params = mapOf("confirm" to "1"), body = payload.toString(), readTimeoutMs = 35_000)
        )

    companion object {
        /**
         * Validates a router profile cleanly across ALL modes:
         * - Control endpoint (:8081/cgi-bin/oc) MUST succeed with Bearer token.
         * - OpenClash controller (:9090) is verified if OpenClash is currently running,
         *   and gracefully tolerated if the router is currently in Kernel AWG or Direct mode!
         */
        fun validateProfile(profile: Profile): Pair<ModeStatus, Boolean> {
            val api = RouterApiClient(profile.controlUrl, profile.controlToken)
            val mode = api.modeGet()
            var clashReachable = false
            if (profile.controllerUrl.isNotBlank()) {
                try {
                    ClashClient(profile.controllerUrl, profile.controllerSecret).configs()
                    clashReachable = true
                } catch (e: Exception) {
                    if (mode.openclashUp) {
                        throw ApiError("OpenClash 正在运行但控制器 (:9090) 验证失败：${e.message}", code = "CLASH_API_FAIL")
                    }
                }
            }
            return mode to clashReachable
        }
    }
}
