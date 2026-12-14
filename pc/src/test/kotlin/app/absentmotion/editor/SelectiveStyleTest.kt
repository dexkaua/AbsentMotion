package app.absentmotion.editor

import app.absentmotion.audio.AudioFx
import app.absentmotion.audio.FxKind
import app.absentmotion.audio.MAX_AUDIO_FX
import app.absentmotion.audio.audioEffects
import app.absentmotion.audio.withAudioEffects
import app.absentmotion.effects.EffectCatalog
import app.absentmotion.effects.EffectDefinition
import app.absentmotion.model.*
import org.junit.Assert.*
import org.junit.Test
import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory

class SelectiveStyleTest {
    private val custom = "added.sample.glow"
    private val catalog = EffectCatalog(listOf(
        EffectDefinition("absent.blur", "blur", "Blur", "blur", "", emptyList()),
        EffectDefinition(custom, "glow", "Custom Glow", "blur", "", emptyList()),
    ))
    private val easing = "cubicBezier 0.7 0.0 0.3 1.0"

    private fun layer(tag: String = "shape", id: Long = 1, start: Int = 0, end: Int = 2000,
                      attrs: Map<String, String> = emptyMap(), vararg children: XmlNode) =
        Layer(XmlNode(tag, mapOf("id" to "$id", "startTime" to "$start", "endTime" to "$end",
            "label" to "Layer $id", "fillType" to "color") + attrs, children.toList()))

    private fun scene(vararg layers: Layer, fps: Int = 30) =
        layers.fold(Scene.create("test", 320, 240, fps, 0)) { scene, layer -> scene.add(layer) }

    private fun track(name: String, value: String) = XmlNode(name, mapOf("value" to value))
    private fun fx(id: String, vararg children: XmlNode) = XmlNode("effect", mapOf("id" to id, "hidden" to "true"), children.toList())
    private fun transform(vararg children: XmlNode) = XmlNode("transform", children = children.toList())
    private fun key(time: String, value: String) = XmlNode("kf", mapOf("t" to time, "v" to value, "e" to easing, "path" to "12,50"))
    private fun keys(name: String, vararg keys: XmlNode) = XmlNode(name, children = keys.toList())
    private fun StyleSnapshot.paste(scene: Scene, vararg fields: StyleField, options: StyleOptions = StyleOptions(),
                                    ids: Set<Long> = setOf(1L), at: Int = 0) =
        apply(scene, ids, at, StyleSelection(choices.filterTo(linkedSetOf()) { fields.isEmpty() || it.field in fields },
            options), catalog)

    @Test fun fullPastePreservesLayerIdentityAndStructuralAttributes() {
        val source = layer(id = 2, attrs = mapOf("font" to "Sans", "blending" to "screen"),
            children = arrayOf(track("fillColor", "#ffaa0000"), transform(track("opacity", "0.5"), track("scale", "2,3")), fx(custom)))
        val destination = layer(start = 500, end = 3300, attrs = mapOf("parent" to "99", "tag" to "violet"),
            children = arrayOf(transform(track("rotation", "30"))))
        val unchanged = layer(id = 3, children = arrayOf(track("fillColor", "#ff0044aa")))
        val before = scene(destination, unchanged)
        val result = StyleSnapshot.capture(source, emptyList()).paste(before)
        val pasted = result.scene.layer(1)!!
        assertEquals(1, result.layers)
        assertEquals(listOf(1L, 3L), result.scene.layers.map { it.id })
        assertSame(before.layer(3)!!.node, result.scene.layer(3)!!.node)
        for (name in listOf("id", "label", "startTime", "endTime", "parent", "tag")) assertEquals(destination.node[name], pasted.node[name])
        assertEquals("screen", pasted.node["blending"])
        assertEquals("#ffaa0000", pasted.node.child("fillColor")?.get("value"))
        assertEquals(listOf(custom), pasted.effects.map { it["id"] })
        assertEquals("2,3", pasted.node.child("transform")?.child("scale")?.get("value"))
    }

    @Test fun individualFieldsAndMultipleGroupsKeepAllOtherTracksAndKeys() {
        val opacity = keys("opacity", key("0.2", "0.2"), key("0.7", "0.9"))
        val position = keys("location", key("0.1", "12,80,0"), key("0.5", "40,60,0"))
        val keepUnknown = track("importedTrack", "keep")
        val source = layer(id = 2, children = arrayOf(transform(track("location", "90,90,0"), track("scale", "2,2"),
            track("rotation", "35"), track("opacity", "0.9")), track("fillColor", "#ff009966")))
        val before = scene(layer(children = arrayOf(transform(position, opacity, keepUnknown))))
        val result = StyleSnapshot.capture(source, emptyList()).paste(before, StyleField.Scale, StyleField.Rotation, StyleField.Solid)
        val target = result.scene.layer(1)!!
        assertEquals("#ff009966", target.node.child("fillColor")?.get("value"))
        val moved = target.node.child("transform")!!
        assertSame(position, moved.child("location"))
        assertSame(opacity, moved.child("opacity"))
        assertSame(keepUnknown, moved.child("importedTrack"))
        assertEquals("2,2", moved.child("scale")?.get("value"))
        assertEquals("35", moved.child("rotation")?.get("value"))
    }

    @Test fun timingModesPreserveCrossTrackOffsetCurvesAndOffscreenKeysAcrossFps() {
        val s = layer(id = 2, start = 700, end = 2700, children = arrayOf(transform(
            keys("rotation", key("0.25", "12"), key("1.25", "45")), keys("scale", key("0.5", "2,2"), key("0.75", "3,3")))))
        val from = scene(s, fps = 24)
        val before = scene(layer(start = 500, end = 1500), fps = 60)
        val clipboard = StyleSnapshot.capture(from.layer(2)!!, from.media)
        fun paste(mode: StyleTime) = clipboard.paste(before, StyleField.Rotation, StyleField.Scale,
            options = StyleOptions(time = mode), at = 800)
        fun times(result: PastedStyle, property: String) = result.scene.layer(1)!!.node.child("transform")!!
            .child(property)!!.children.map { it["t"]!!.toDouble() }
        val relative = paste(StyleTime.Relative)
        assertEquals(listOf(0.5, 2.5), times(relative, "rotation"))
        assertTrue(relative.notes.isNotEmpty())
        assertEquals(listOf(0.25, 1.25), times(paste(StyleTime.Fit), "rotation"))
        val playhead = paste(StyleTime.Playhead)
        assertEquals(0.3, times(playhead, "rotation")[0], 1e-9)
        assertEquals(0.8, times(playhead, "scale")[0], 1e-9)
        val pastedKey = playhead.scene.layer(1)!!.node.child("transform")!!.child("rotation")!!.children.first()
        assertEquals(easing, pastedKey["e"])
        assertEquals("12,50", pastedKey["path"])
    }

    @Test fun mergeKeepsUnmatchedKeysAndUsesIncomingKeyAtEqualTime() {
        val original = keys("rotation", key("0.25", "20"), key("0.75", "70"))
        val incoming = keys("rotation", key("0.250", "21"), key("0.5", "45"))
        val clipboard = StyleSnapshot.capture(layer(children = arrayOf(transform(incoming))), emptyList())
        val before = scene(layer(children = arrayOf(transform(original))))
        val merged = clipboard.paste(before, StyleField.Rotation, options = StyleOptions(merge = true))
        val track = merged.scene.layer(1)!!.node.child("transform")!!.child("rotation")!!
        assertEquals(mapOf(0.25 to "21", 0.5 to "45", 0.75 to "70"), track.children.associate { it["t"]!!.toDouble() to it["v"] })
        assertEquals(2, clipboard.paste(before, StyleField.Rotation).scene.layer(1)!!
            .node.child("transform")!!.child("rotation")!!.children.size)
    }

    @Test fun individuallySelectedCustomEffectsKeepOrderStateAndCurvesAndCanAppend() {
        val source = layer(children = arrayOf(fx("absent.blur"), fx(custom, keys("amount", key("0.3", "20"))), fx(custom)))
        val before = scene(layer(children = arrayOf(fx("absent.blur"))))
        val clipboard = StyleSnapshot.capture(source, emptyList())
        val picked = clipboard.choices.filterTo(linkedSetOf()) { it.effect == custom }
        fun paste(append: Boolean) = clipboard.apply(before, setOf(1L), 0,
            StyleSelection(picked, StyleOptions(effects = if (append) StyleEffectMode.Append else StyleEffectMode.Replace)), catalog).scene.layer(1)!!.effects
        val replace = paste(false)
        assertEquals(listOf(custom, custom), replace.map { it["id"] })
        assertEquals("true", replace.first()["hidden"])
        assertEquals(easing, replace.first().child("amount")!!.children.first()["e"])
        assertEquals(listOf("absent.blur", custom, custom), paste(true).map { it["id"] })
        val unavailable = clipboard.rows(before, setOf(1L), EffectCatalog()).single { it.choice.effect == custom && it.choice.occurrence == 0 }
        assertEquals(StyleUnavailable.Effect, unavailable.availability.reason)
    }

    @Test fun replacingMatchingEffectsKeepsTheOtherOccurrencesAndTheirPositions() {
        val source = layer(children = arrayOf(fx(custom), fx(custom, track("amount", "23"))))
        val first = fx(custom, track("amount", "10"))
        val between = fx("absent.blur")
        val second = fx(custom, track("amount", "20"))
        val clipboard = StyleSnapshot.capture(source, emptyList())
        val choice = clipboard.choices.single { it.effect == custom && it.occurrence == 1 }
        val scene = scene(layer(children = arrayOf(first, between, second)))
        val result = clipboard.apply(scene, setOf(1L), 0, StyleSelection(setOf(choice), StyleOptions()), catalog)
        val effects = result.scene.layer(1)!!.effects
        assertEquals(listOf(custom, "absent.blur", custom), effects.map { it["id"] })
        assertSame(first, effects[0])
        assertSame(between, effects[1])
        assertEquals("23", effects[2].child("amount")?.get("value"))
    }

    @Test fun audioAppendReportsCapacityWithoutDiscardingDestinationEffects() {
        val kind = FxKind.entries.first { it.units == 1 }
        val item = AudioFx.of(kind)
        val audio = layer("audio", attrs = mapOf("src" to "clip.wav"))
        val before = scene(audio.withAudioEffects(List(MAX_AUDIO_FX) { item }))
        val clipboard = StyleSnapshot.capture(audio.withAudioEffects(listOf(item)), emptyList())
        val result = clipboard.paste(before, StyleField.AudioEffects, options = StyleOptions(effects = StyleEffectMode.Append))
        assertSame(before.node, result.scene.node)
        assertEquals(1, result.skipped)
        assertTrue(result.notes.isNotEmpty())
    }

    @Test fun crossTypeAndLockedTargetsAreReportedAndTextContentsStayLocal() {
        val source = layer("text", 9, attrs = mapOf("font" to "Imported Face", "align" to "center", "size" to "42"),
            children = arrayOf(XmlNode("content", text = "Source text")))
        val text = layer("text", attrs = mapOf("font" to "Default"),
            children = arrayOf(XmlNode("content", text = "Destination text")))
        val audio = layer("audio", 2, attrs = mapOf("src" to "asset://audio"))
        val locked = layer("text", 3, attrs = mapOf("lock" to "all"))
        val before = scene(text, audio, locked)
        val result = StyleSnapshot.capture(source, emptyList()).paste(before, StyleField.Font, StyleField.TextAlign, StyleField.TextSize,
            ids = setOf(1L, 2L, 3L))
        assertEquals(1, result.layers)
        assertEquals(2, result.skipped)
        assertEquals("Destination text", result.scene.layer(1)!!.content)
        assertEquals("Imported Face", result.scene.layer(1)!!.font)
        assertSame(before.layer(2)!!.node, result.scene.layer(2)!!.node)
        assertSame(before.layer(3)!!.node, result.scene.layer(3)!!.node)
    }

    @Test fun clipboardIsIndependentOfSourceEditsDeletionAndOldProjectXml() {
        val original = Scene.parse("""<scene width="320" height="240" fps="24"><shape id="9" startTime="0" endTime="1000" fillType="color"><fillColor value="#ff880000"/></shape></scene>""")
        val source = original.layer(9)!!
        val clipboard = StyleSnapshot.capture(source, original.media)
        assertEquals(1, clipboard.version)
        assertNull(original.remove(9).layer(9))
        val nextProject = scene(layer(), fps = 48)
        val pasted = clipboard.paste(nextProject, StyleField.Solid).scene.layer(1)!!
        assertEquals("#ff880000", pasted.node.child("fillColor")?.get("value"))
        assertNotSame(source.node.child("fillColor"), pasted.node.child("fillColor"))
    }

    @Test fun effectsCanReuseDeclaredResourcesAndRejectMissingReferences() {
        val uri = "content://effect-sound"
        val effect = fx(custom).with("src", uri)
        val source = layer(children = arrayOf(effect))
        val target = scene(layer())
        val media = MediaDeclaration(XmlNode("media", mapOf("uri" to uri, "filename" to "sample.wav")))
        val style = StyleSnapshot.capture(source, listOf(media))
        val result = style.paste(target, StyleField.Effect)
        assertEquals(setOf(uri), style.uris)
        assertEquals(media.filename, result.scene.media(uri)?.filename)
        assertEquals(effect, result.scene.layer(1)!!.effects.single())
        assertSame(target.node, StyleSnapshot.capture(source, emptyList()).paste(target, StyleField.Effect).scene.node)
    }

    @Test fun mediaTimingAndAudioTransferWithoutReplacingMediaOrTrims() {
        val speed = keys("speedMap", key("100000000", "1"), key("600000000", "0.5"))
        val source = layer(attrs = mapOf("fillType" to "media", "fillVideo" to "source.mp4", "inTime" to "100", "loop" to "true"),
            children = arrayOf(speed, keys("gain", key("0", "0.2"), key("1", "0.8"))))
        val destination = layer(attrs = mapOf("fillType" to "media", "fillVideo" to "destination.mp4", "inTime" to "300", "outTime" to "3000"))
        val snapshot = StyleSnapshot.capture(source, emptyList())
        val result = snapshot.paste(scene(destination), StyleField.Speed, StyleField.MediaLoop, StyleField.Volume).scene.layer(1)!!
        assertEquals("destination.mp4", result.mediaFill!!.uri)
        assertEquals("300", result.node["inTime"])
        assertEquals("3000", result.node["outTime"])
        assertEquals("true", result.node["loop"])
        assertEquals(listOf(300_000_000f, 800_000_000f), result.node.child("speedMap")!!.keyframes.map { it.t })
        assertEquals(listOf("0.2", "0.8"), result.node.child("gain")!!.keyframes.map { it.v })
        assertFalse(snapshot.uris.contains("source.mp4"))
    }

    @Test fun clippingResolvesAgainstDestinationOrderAndRejectsLinkedValues() {
        val link = XmlNode("valueLink", mapOf("layer" to "8"))
        val source = layer(id = 5, attrs = mapOf("clippingMask" to "true"), children = arrayOf(
            transform(XmlNode("scale", children = listOf(link)))))
        val before = scene(layer(), layer(id = 3))
        val clipboard = StyleSnapshot.capture(source, emptyList())
        val pasted = clipboard.paste(before, StyleField.Clip, StyleField.Scale, ids = setOf(1L, 3L))
        assertEquals(1, pasted.skipped)
        assertNull(pasted.scene.layer(1)!!.node["clippingMask"])
        assertEquals("true", pasted.scene.layer(3)!!.node["clippingMask"])
        assertNull(pasted.scene.layer(3)!!.node.child("transform"))
    }

    @Test fun batchUsesOneHistoryEntryAndCreatesIndependentTracksWithoutMediaCopies() {
        val position = keys("location", *(0..120).map { key((it / 120.0).toString(), "$it,40,0") }.toTypedArray())
        val source = layer(id = 100, children = arrayOf(transform(position), fx(custom)))
        val before = scene(*(1L..64L).map { layer(id = it) }.toTypedArray())
        val clipboard = StyleSnapshot.capture(source, emptyList())
        val allocation = ManagementFactory.getThreadMXBean() as? ThreadMXBean
        val startingBytes = allocation?.currentThreadAllocatedBytes ?: -1L
        val start = System.nanoTime()
        val result = clipboard.paste(before, StyleField.Position, StyleField.Effect, ids = (1L..64L).toSet())
        val timeMs = (System.nanoTime() - start) / 1_000_000
        val allocatedBytes = (allocation?.currentThreadAllocatedBytes ?: -1L) - startingBytes
        println("64 layers, 7,744 keyframes: ${timeMs} ms, ${allocatedBytes} bytes allocated")
        assertTrue("Model-only paste exceeded 5 seconds", timeMs < 5_000)
        assertTrue("Model-only paste exceeded 32 MiB of allocations", allocatedBytes < 32L * 1024 * 1024)
        assertEquals(64, result.layers)
        assertTrue(result.scene.media.isEmpty())
        val first = result.scene.layer(1)!!
        val second = result.scene.layer(2)!!
        assertEquals(first.effects, second.effects)
        assertNotSame(first.effects.single(), second.effects.single())
        assertNotSame(first.node.child("transform")!!.child("location"), second.node.child("transform")!!.child("location"))
        assertEquals(121, second.node.child("transform")!!.child("location")!!.children.size)
        var current = before
        val history = EditHistory({ current }) { next, _ -> current = next }
        history.edit(null, result.scene)
        history.undo()
        assertSame(before.node, current.node)
        assertFalse(history.canUndo)
        history.redo()
        assertSame(result.scene.node, current.node)
    }
}
