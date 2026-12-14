package app.absentmotion.editor

import app.absentmotion.effects.EffectCatalog
import app.absentmotion.model.*
import app.absentmotion.shapeNode
import org.junit.Assert.*
import org.junit.Test

class StylePasteTest {
    private fun box(id: Long, start: Int = 0, end: Int = 2000, children: List<XmlNode> = emptyList()) =
        Layer(shapeNode("shape", mapOf("fillType" to "color", "s" to ".rect"), children, id, start, end))

    private fun project(vararg layers: Layer) =
        layers.fold(Scene.create("p", 100, 100, 30, 0)) { scene, layer -> scene.add(layer) }

    private fun transform(vararg nodes: XmlNode) = XmlNode("transform", children = nodes.toList())
    private fun value(name: String, value: String) = XmlNode(name, mapOf("value" to value))
    private fun Scene.pasteStyle(source: Layer, vararg fields: StyleField) =
        StyleSnapshot.capture(source, emptyList()).apply(this, setOf(1L), 0,
            StyleSelection(fields.mapTo(hashSetOf()) { StyleChoice(it) }, StyleOptions()), EffectCatalog())

    @Test fun copyingDefaultOpacityClearsOnlyTheOpacityOverride() {
        val position = value("location", "12,34,0")
        val target = box(1, children = listOf(transform(value("opacity", "0.3"), position)))
        val out = project(target).pasteStyle(box(9), StyleField.Opacity).scene.layer(1)!!
        assertNull(out.node.child("transform")!!.child("opacity"))
        assertEquals(position, out.node.child("transform")!!.child("location"))
    }

    @Test fun staticOpacityChangesTheBaseOfTheDestinationsFade() {
        val faded = project(box(1)).withAnimation(1, MotionSlot.In, "fade", 400)
        val source = box(9, children = listOf(transform(value("opacity", "0.5"))))
        val out = faded.pasteStyle(source, StyleField.Opacity).scene.layer(1)!!
        val keys = out.node.child("transform")!!.child("opacity")!!.keyframes
        assertEquals("fade", out.motion(MotionSlot.In)?.id)
        assertTrue(keys.all { it.gen == "in" })
        assertEquals(0f, keys.first().v.toFloat(), 0.001f)
        assertEquals(0.5f, keys.last().v.toFloat(), 0.001f)
    }

    @Test fun motionLoopCopiesItsGeneratedEffectWithoutReschedulingTheClip() {
        val source = project(box(9)).withAnimation(9, MotionSlot.Loop, "pulse", 1000).layer(9)!!
        val target = box(1, 600, 5600)
        val out = project(target).pasteStyle(source, StyleField.MotionLoop).scene.layer(1)!!
        assertEquals("pulse", out.motion(MotionSlot.Loop)?.id)
        assertEquals(1000, out.motion(MotionSlot.Loop)?.ms)
        assertEquals(target.startTime, out.startTime)
        assertEquals(target.endTime, out.endTime)
        assertEquals(source.effects.single(), out.effects.single())
        val style = StyleSnapshot.capture(source, emptyList())
        val fit = style.apply(project(target), setOf(1L), 0, StyleSelection(setOf(StyleChoice(StyleField.MotionLoop)),
            StyleOptions(time = StyleTime.Fit)), EffectCatalog()).scene.layer(1)!!
        assertEquals(2500, fit.motion(MotionSlot.Loop)?.ms)
        assertEquals(0.4, fit.effects.single().effectProperty("frequency")!!["value"]!!.toDouble(), 0.001)
    }

    @Test fun pairedTransitionsAreUnavailableBecauseTheyCanChangeClipTiming() {
        val cut = project(box(9, 0, 2000), box(10, 2000, 4000))
            .withTransition(9, 10, TransitionKind.CrossDissolve, 500).scene
        val targets = project(box(1, 0, 2000), box(2, 2000, 3000))
        val source = cut.layer(9)!!
        assertEquals(true, source.motion(MotionSlot.Out)?.transition)
        val result = targets.pasteStyle(source, StyleField.MotionOut)
        assertSame(targets.node, result.scene.node)
        assertEquals(1, result.skipped)
        val choices = StyleSnapshot.capture(source, emptyList()).rows(targets, setOf(1L), EffectCatalog())
        assertEquals(StyleUnavailable.Transition, choices.single { it.choice.field == StyleField.MotionOut }.availability.reason)
    }
}
