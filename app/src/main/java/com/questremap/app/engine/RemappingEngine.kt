package com.questremap.app.engine

import com.questremap.app.model.Control
import com.questremap.app.model.ControlMapping
import com.questremap.app.model.ControllerProfile
import com.questremap.app.model.Hand

data class MappingConflict(val output: Control, val sources: List<Control>)

object RemappingEngine {
    fun isSupportedMapping(source: Control, target: Control): Boolean =
        source.analog == target.analog

    fun outputFor(
        source: Control,
        profile: ControllerProfile,
        globallyEnabled: Boolean
    ): Control {
        if (!globallyEnabled) return source
        return profile.mappings.firstOrNull { it.source == source && it.enabled }?.target ?: source
    }

    fun setMapping(profile: ControllerProfile, source: Control, target: Control) {
        if (!isSupportedMapping(source, target)) return
        profile.mappings.removeAll { it.source == source }
        if (source != target) profile.mappings.add(ControlMapping(source, target))
    }

    fun setEnabled(profile: ControllerProfile, source: Control, enabled: Boolean) {
        val index = profile.mappings.indexOfFirst { it.source == source }
        if (index >= 0) {
            profile.mappings[index] = profile.mappings[index].copy(enabled = enabled)
        }
    }

    fun conflicts(profile: ControllerProfile): List<MappingConflict> =
        profile.mappings
            .filter { it.enabled }
            .groupBy { it.target }
            .filterValues { it.size > 1 }
            .map { (target, mappings) ->
                MappingConflict(target, mappings.map { it.source })
            }

    fun restoreOriginal(profile: ControllerProfile) {
        profile.mappings.clear()
    }

    fun controlsFor(hand: Hand): List<Control> = Control.entries.filter { it.hand == hand }

    fun mappingsFor(profile: ControllerProfile, hand: Hand): List<ControlMapping> =
        profile.mappings.filter { it.source.hand == hand }
}
