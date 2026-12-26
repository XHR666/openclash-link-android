package io.github.xhr666.openclashlink.ssh

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) credential vault & metadata store for SSH hosts.
 * - Host metadata (name, IP, port, fingerprint, routePolicy) lives in private prefs (no secrets).
 * - Passwords, PEM private keys, and passphrases are encrypted with a non-exportable Android Keystore
 *   AES-256-GCM key and stored separately; never logged or included in ordinary profile backups.
 */
object SshVault {
    private const val PREFS_META = "openclash_link_ssh_hosts"
    private const val PREFS_SECRETS = "openclash_link_ssh_vault"
    private const val KEY_HOSTS = "hosts_json"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "openclash_link_ssh_master_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        val parts = encoded.split(':', limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun secretPrefs(ctx: Context) = ctx.getSharedPreferences(PREFS_SECRETS, Context.MODE_PRIVATE)
    private fun metaPrefs(ctx: Context) = ctx.getSharedPreferences(PREFS_META, Context.MODE_PRIVATE)

    fun saveSecret(ctx: Context, hostId: String, secret: String?, passphrase: String?) {
        val editor = secretPrefs(ctx).edit()
        if (!secret.isNullOrEmpty()) {
            editor.putString("sec_$hostId", encrypt(secret))
        }
        if (passphrase != null) {
            if (passphrase.isEmpty()) editor.remove("pass_$hostId")
            else editor.putString("pass_$hostId", encrypt(passphrase))
        }
        editor.apply()
    }

    fun readSecret(ctx: Context, hostId: String): String? {
        val enc = secretPrefs(ctx).getString("sec_$hostId", null) ?: return null
        return decrypt(enc)
    }

    fun readPassphrase(ctx: Context, hostId: String): String? {
        val enc = secretPrefs(ctx).getString("pass_$hostId", null) ?: return null
        return decrypt(enc)
    }

    fun hasSecret(ctx: Context, hostId: String): Boolean =
        !secretPrefs(ctx).getString("sec_$hostId", null).isNullOrEmpty()

    fun hasPassphrase(ctx: Context, hostId: String): Boolean =
        !secretPrefs(ctx).getString("pass_$hostId", null).isNullOrEmpty()

    fun deleteSecret(ctx: Context, hostId: String) {
        secretPrefs(ctx).edit()
            .remove("sec_$hostId")
            .remove("pass_$hostId")
            .apply()
    }

    fun loadHosts(ctx: Context): List<SshHostConfig> {
        val raw = metaPrefs(ctx).getString(KEY_HOSTS, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<SshHostConfig>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id", "").trim()
            if (id.isEmpty()) continue
            out.add(
                SshHostConfig(
                    id = id,
                    name = o.optString("name", ""),
                    type = SshHostType.fromWire(o.optString("type", "router")),
                    host = o.optString("host", ""),
                    port = o.optInt("port", 22).coerceIn(1, 65535),
                    wanHost = o.optString("wan_host", ""),
                    wanPort = o.optInt("wan_port", 22).coerceIn(1, 65535),
                    username = o.optString("username", "root").ifBlank { "root" },
                    authType = SshAuthType.fromWire(o.optString("auth_type", "password")),
                    routePolicy = SshRoutePolicy.fromWire(o.optString("route_policy", "auto")),
                    hasSecret = hasSecret(ctx, id),
                    hasPassphrase = hasPassphrase(ctx, id),
                    trustedFingerprint = o.optString("trusted_fp", ""),
                    lastConnected = o.optLong("last_connected", 0L),
                    lastRoute = o.optString("last_route", "")
                )
            )
        }
        return out
    }

    fun saveHosts(ctx: Context, hosts: List<SshHostConfig>) {
        val arr = JSONArray()
        hosts.forEach { h ->
            arr.put(JSONObject().apply {
                put("id", h.id)
                put("name", h.name)
                put("type", h.type.wire)
                put("host", h.host)
                put("port", h.port)
                put("wan_host", h.wanHost)
                put("wan_port", h.wanPort)
                put("username", h.username)
                put("auth_type", h.authType.wire)
                put("route_policy", h.routePolicy.wire)
                put("trusted_fp", h.trustedFingerprint)
                put("last_connected", h.lastConnected)
                put("last_route", h.lastRoute)
            })
        }
        metaPrefs(ctx).edit().putString(KEY_HOSTS, arr.toString()).apply()
    }

    fun upsertHost(ctx: Context, host: SshHostConfig, newSecret: String?, newPassphrase: String?): List<SshHostConfig> {
        if (!newSecret.isNullOrEmpty() || newPassphrase != null) {
            saveSecret(ctx, host.id, newSecret, newPassphrase)
        }
        val list = loadHosts(ctx).toMutableList()
        val idx = list.indexOfFirst { it.id == host.id }
        val updated = host.copy(
            hasSecret = hasSecret(ctx, host.id),
            hasPassphrase = hasPassphrase(ctx, host.id)
        )
        if (idx >= 0) list[idx] = updated else list.add(0, updated)
        saveHosts(ctx, list)
        return list
    }

    fun updateFingerprintAndStats(
        ctx: Context,
        hostId: String,
        fingerprint: String? = null,
        lastRoute: String? = null,
        lastConnected: Long? = null
    ): List<SshHostConfig> {
        val list = loadHosts(ctx).map { h ->
            if (h.id != hostId) h else h.copy(
                trustedFingerprint = fingerprint ?: h.trustedFingerprint,
                lastRoute = lastRoute ?: h.lastRoute,
                lastConnected = lastConnected ?: h.lastConnected
            )
        }
        saveHosts(ctx, list)
        return list
    }

    fun deleteHost(ctx: Context, hostId: String): List<SshHostConfig> {
        deleteSecret(ctx, hostId)
        val list = loadHosts(ctx).filterNot { it.id == hostId }
        saveHosts(ctx, list)
        return list
    }
}
