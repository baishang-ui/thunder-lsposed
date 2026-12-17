package io.github.baishangui.thunder

import org.junit.Assert.*
import org.junit.Test

class WorkbenchCatalogTest {
    private fun Settings.edit(id: String, value: Any) = WorkbenchCatalog.edit(this, requireNotNull(WorkbenchCatalog.parameter(id)), value)

    @Test fun firstEditActivatesOnlyItsOwnAdjustment() {
        val paused = Settings(enabled = false, panel = Area(blur = true, radius = 102, tint = true),
            styles = StyleSettings(switches = mapOf("panel" to false)))
        val changed = paused.edit("panel_radius", 102)
        val runtime = HookConfig(changed.bundle())
        assertFalse(runtime.enabled)
        assertTrue(runtime.shade.blur)
        assertEquals(102, runtime.shade.radius)
        assertFalse(runtime.shade.tint)
        assertEquals(changed, Settings.parse(changed.json()))
    }

    @Test fun cloudEditsDoNotStartMotionOrChangeOtherSurfaces() {
        val capsule = Settings().edit("cloud_height", 39)
        assertFalse(HookConfig(capsule.bundle()).cloudAnimationEnabled)
        val motion = capsule.edit("cloud_animation_duration", 420).edit("cloud_animation_curve", 2)
        val lock = motion.edit("cloud_lock_corner", 30)
        val runtime = HookConfig(lock.bundle())
        assertTrue(runtime.cloudAnimationEnabled)
        assertEquals(420, runtime.cloudAnimationDuration)
        assertEquals(2, runtime.cloudAnimationCurve)
        assertEquals(30, runtime.lockCardArea().corner)
        assertFalse(runtime.cloudNotificationArea().cornerEnabled)
        val reset = HookConfig(WorkbenchCatalog.restore(lock, WorkbenchSection.CloudMotion).bundle())
        assertFalse(reset.cloudAnimationEnabled)
        assertTrue(reset.cloudHeightEnabled)
        assertTrue(reset.lockCardArea().cornerEnabled)
    }

    @Test fun tileAndSliderOverridesResetIndependently() {
        val edited = Settings().edit("qs_slider_radius", 75).edit("qs_slider_corner", 15)
            .edit("qs_small_color", 0x44112233)
        val reset = WorkbenchCatalog.restore(edited, WorkbenchSection.SliderTile, "qs_slider_blur")
        val runtime = HookConfig(reset.bundle())
        assertFalse(runtime.tileArea("qs_slider").blur)
        assertTrue(runtime.tileArea("qs_slider").cornerEnabled)
        assertTrue(runtime.tileArea("qs_small").tint)
        assertFalse(runtime.tileArea("qs_wide").tint)
    }

    @Test fun directSwitchAndIconSelectionKeepTheirPeers() {
        val edited = Settings().edit("volume_liquid_entrance", true).edit("volume_width", 64)
            .edit("status_bar_stack_signals", true)
        val reset = WorkbenchCatalog.restore(edited, WorkbenchSection.VolumeSize)
        val icons = WorkbenchCatalog.selectIcons(reset, setOf(0, 3, 9))
        assertEquals(1 or 8 or 512, HookConfig(icons.bundle()).hiddenStatusIcons)
        val runtime = HookConfig(WorkbenchCatalog.selectIcons(icons, emptySet()).bundle())
        assertTrue(runtime.statusBarStackSignals)
        assertEquals(0, runtime.hiddenStatusIcons)
        assertTrue(runtime.volumeLiquidEntrance)
        assertFalse(runtime.volumeSize)
    }

    @Test fun allParameterEditsAreReachableWithoutEnablingAnyGroup() {
        for (parameter in WorkbenchCatalog.parameters) {
            val value: Any = when {
                parameter.color -> 0x44123456
                parameter.choices != null -> parameter.choiceValues.last()
                parameter.range != null -> parameter.range.last
                else -> true
            }
            val edited = WorkbenchCatalog.edit(Settings(), parameter, value)
            val result = edited.bundle()
            assertTrue(parameter.id, parameter.applied(result))
            assertEquals(parameter.id, listOf(parameter.group), HookConfig.STYLE_KEYS.filter { result.getBoolean("style_$it") })
            if (parameter.section.expandable) {
                val reset = WorkbenchCatalog.restore(edited, parameter.section).bundle()
                assertFalse(parameter.id, reset.getBoolean("style_${parameter.group}"))
            }
        }
    }

    @Test fun clockAndGestureSizeDoNotNeedParentSwitches() {
        val settings = Settings().edit("status_bar_clock_seconds", true).edit("gesture_length", 172)
        val runtime = HookConfig(settings.bundle())
        assertTrue(runtime.statusBarClock && runtime.statusBarClockSeconds)
        assertTrue(runtime.gestureStyle)
        assertEquals(172, runtime.gestureLength)
        val material = settings.edit("gesture_radius", 42)
        val restored = WorkbenchCatalog.restore(material, WorkbenchSection.GestureMaterial)
        assertFalse(HookConfig(restored.bundle()).gestureArea.blur)
        assertEquals(172, HookConfig(restored.bundle()).gestureLength)
        val original = WorkbenchCatalog.restore(restored, WorkbenchSection.GestureSize)
        assertFalse(HookConfig(original.bundle()).gestureStyle)
        assertTrue(HookConfig(original.bundle()).statusBarClockSeconds)
    }

    @Test fun everyPageContainsItsSearchTargetsExactlyOnce() {
        val sections = WorkbenchCatalog.areas.values.flatten().flatMap { WorkbenchCatalog.sections(it).values.flatten() }
        val ids = sections.flatMap(WorkbenchCatalog::controls).map { it.id }
        assertEquals(ids.distinct(), ids)
        assertEquals(WorkbenchCatalog.parameters.map { it.id }.toSet(), ids.toSet())
    }
}
