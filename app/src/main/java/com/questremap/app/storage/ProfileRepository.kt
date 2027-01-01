package com.questremap.app.storage

import android.content.Context
import com.questremap.app.engine.RemappingEngine
import com.questremap.app.model.Control
import com.questremap.app.model.ControlMapping
import com.questremap.app.model.ControllerProfile
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class ProfileRepository(context: Context) {
    private val prefs = context.getSharedPreferences("questremap_profiles", Context.MODE_PRIVATE)
    var loadWarning: String? = null
        private set

    fun loadProfiles(): MutableList<ControllerProfile> {
        loadWarning = null
        val raw = prefs.getString(KEY_PROFILES, null)
        if (raw.isNullOrBlank()) return defaultProfiles().also(::saveProfiles)
        return try {
            val array = JSONArray(raw)
            MutableList(array.length()) { index ->
                val item = array.getJSONObject(index)
                val mappings = item.optJSONArray("mappings") ?: JSONArray()
                val entries = MutableList(mappings.length()) { mapIndex ->
                    val mapping = mappings.getJSONObject(mapIndex)
                    ControlMapping(
                        source = Control.valueOf(mapping.getString("source")),
                        target = Control.valueOf(mapping.getString("target")),
                        enabled = mapping.optBoolean("enabled", true)
                    )
                }.distinctBy { it.source }.toMutableList()
                ControllerProfile(
                    id = item.getString("id"),
                    name = item.getString("name"),
                    mappings = entries
                )
            }.ifEmpty {
                loadWarning = "Saved profiles were empty. A fresh profile set has been loaded."
                defaultProfiles().also(::saveProfiles)
            }
        } catch (exception: Exception) {
            loadWarning = "Saved profile data could not be read (${exception.message ?: "invalid data"}). A fresh profile set has been loaded."
            defaultProfiles().also(::saveProfiles)
        }
    }

    fun saveProfiles(profiles: List<ControllerProfile>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            val mappings = JSONArray()
            profile.mappings.forEach { mapping ->
                mappings.put(
                    JSONObject()
                        .put("source", mapping.source.name)
                        .put("target", mapping.target.name)
                        .put("enabled", mapping.enabled)
                )
            }
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("mappings", mappings)
            )
        }
        prefs.edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun activeProfileId(): String? = prefs.getString(KEY_ACTIVE_PROFILE, null)

    fun setActiveProfile(id: String) {
        prefs.edit().putString(KEY_ACTIVE_PROFILE, id).apply()
    }

    fun isRemappingEnabled(): Boolean = prefs.getBoolean(KEY_ENABLED, true)

    fun setRemappingEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun exportJson(
        profiles: List<ControllerProfile>,
        activeProfileId: String,
        remappingEnabled: Boolean
    ): String {
        val root = JSONObject()
            .put("format", "questremap-profile-export")
            .put("version", 1)
            .put("activeProfileId", activeProfileId)
            .put("remappingEnabled", remappingEnabled)
        val profilesJson = JSONArray()
        profiles.forEach { profile ->
            val mappings = JSONArray()
            profile.mappings.forEach { mapping ->
                mappings.put(
                    JSONObject()
                        .put("source", mapping.source.name)
                        .put("target", mapping.target.name)
                        .put("enabled", mapping.enabled)
                )
            }
            profilesJson.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("mappings", mappings)
            )
        }
        return root.put("profiles", profilesJson).toString(2)
    }

    fun importJson(json: String): ImportResult {
        return try {
            val root = JSONObject(json)
            if (root.optString("format") != "questremap-profile-export") {
                return ImportResult.Error("This is not a QuestRemap profile export.")
            }
            if (root.optInt("version", -1) != 1) {
                return ImportResult.Error("Unsupported profile export version.")
            }
            val profilesJson = root.optJSONArray("profiles")
                ?: return ImportResult.Error("The export contains no profile list.")
            if (profilesJson.length() == 0) {
                return ImportResult.Error("The export contains no profiles.")
            }
            val imported = mutableListOf<ControllerProfile>()
            for (index in 0 until profilesJson.length()) {
                val profileJson = profilesJson.getJSONObject(index)
                val id = profileJson.optString("id").ifBlank { UUID.randomUUID().toString() }
                val name = profileJson.optString("name").trim()
                if (name.isBlank()) {
                    return ImportResult.Error("Profile ${index + 1} has no name.")
                }
                val mappings = mutableListOf<ControlMapping>()
                val mappingJson = profileJson.optJSONArray("mappings") ?: JSONArray()
                for (mappingIndex in 0 until mappingJson.length()) {
                    val item = mappingJson.getJSONObject(mappingIndex)
                    val source = runCatching {
                        Control.valueOf(item.optString("source"))
                    }.getOrNull() ?: return ImportResult.Error(
                        "Profile '$name' contains an unknown source control."
                    )
                    val target = runCatching {
                        Control.valueOf(item.optString("target"))
                    }.getOrNull() ?: return ImportResult.Error(
                        "Profile '$name' contains an unknown target control."
                    )
                    if (!RemappingEngine.isSupportedMapping(source, target)) {
                        return ImportResult.Error(
                            "Profile '$name' contains unsupported digital/analog mapping from ${source.label}."
                        )
                    }
                    mappings.removeAll { it.source == source }
                    mappings.add(
                        ControlMapping(
                            source,
                            target,
                            item.optBoolean("enabled", true)
                        )
                    )
                }
                imported.add(ControllerProfile(id, name, mappings))
            }
            val names = imported.groupBy { it.name.lowercase() }.filterValues { it.size > 1 }.keys
            if (names.isNotEmpty()) {
                return ImportResult.Error("Profile names must be unique.")
            }
            val activeId = root.optString("activeProfileId")
                .takeIf { imported.any { profile -> profile.id == it } }
                ?: imported.first().id
            ImportResult.Success(imported, activeId, root.optBoolean("remappingEnabled", true))
        } catch (exception: Exception) {
            ImportResult.Error("Profile import failed: ${exception.message ?: "invalid JSON"}")
        }
    }

    sealed class ImportResult {
        data class Success(
            val profiles: List<ControllerProfile>,
            val activeProfileId: String,
            val remappingEnabled: Boolean
        ) : ImportResult()
        data class Error(val message: String) : ImportResult()
    }

    private fun defaultProfiles() = mutableListOf(
        ControllerProfile(UUID.randomUUID().toString(), "Default"),
        ControllerProfile(UUID.randomUUID().toString(), "Gaming"),
        ControllerProfile(UUID.randomUUID().toString(), "Accessibility")
    )

    companion object {
        private const val KEY_PROFILES = "profiles"
        private const val KEY_ACTIVE_PROFILE = "active_profile"
        private const val KEY_ENABLED = "remapping_enabled"
    }
}
