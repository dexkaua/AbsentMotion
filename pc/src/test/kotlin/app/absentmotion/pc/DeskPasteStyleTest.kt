package app.absentmotion.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import app.absentmotion.R
import app.absentmotion.desk.DeskApp
import app.absentmotion.desk.DeskAppState
import app.absentmotion.desk.DeskBack
import app.absentmotion.desk.DeskWindow
import app.absentmotion.desk.Strings
import app.absentmotion.editor.MultiSelect
import app.absentmotion.editor.copySelected
import app.absentmotion.editor.copyStyle
import app.absentmotion.editor.deleteSelected
import app.absentmotion.editor.StyleClipboard
import app.absentmotion.editor.StyleAvailability
import app.absentmotion.editor.StyleChoice
import app.absentmotion.editor.StyleField
import app.absentmotion.editor.StyleRow
import app.absentmotion.editor.StyleSelection
import app.absentmotion.editor.StyleTime
import app.absentmotion.editor.StyleUnavailable
import app.absentmotion.editor.quickStylePaste
import app.absentmotion.ui.editor.SelectiveStyleDialog
import app.absentmotion.ui.editor.StylePasteHost
import app.absentmotion.model.Scene
import app.absentmotion.model.effects
import app.absentmotion.ui.editor.LocalWide
import app.absentmotion.ui.editor.Timeline
import app.absentmotion.ui.onboarding.ONBOARDING_DONE
import app.absentmotion.ui.theme.Am
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

@OptIn(ExperimentalTestApi::class)
class DeskPasteStyleTest {
    private val shots = File("build/ui-shots/paste-style").also { it.mkdirs() }

    @After fun clear() { MultiSelect.clear(); DeskWindow.chrome = DeskWindow.Chrome() }

    private fun scene() = Scene.parse("""
        <scene title="Styles" width="640" height="360" fps="30" totalTime="3000" bgcolor="#ff1b1d27">
            <shape id="1" label="Source" startTime="0" endTime="3000" fillType="color" s=".rect" blending="screen">
                <transform><location value="120,180,0"/><opacity value="0.5"/></transform><fillColor value="#ffff3030"/>
                <property name="size" type="vec2" value="60,60"/>
                <border direction="outside" id="1"><color value="#ffffffff"/><size value="8"/></border>
                <effect id="absent.glow" hidden="false"><property name="radius" type="float" value="40"/></effect>
            </shape>
            <shape id="2" label="Target" startTime="0" endTime="3000" fillType="color" s=".rect">
                <transform><location value="320,180,0"/></transform><fillColor value="#ff3060ff"/><property name="size" type="vec2" value="60,60"/>
            </shape>
            <shape id="3" label="Third" startTime="0" endTime="3000" fillType="color" s=".rect">
                <transform><location value="520,180,0"/></transform><fillColor value="#ff30ff60"/><property name="size" type="vec2" value="60,60"/>
            </shape>
        </scene>
    """.trimIndent())

    private fun ComposeUiTest.shot(name: String) {
        waitForIdle()
        mainClock.advanceTimeBy(300)
        waitForIdle()
        ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", shots.resolve("$name.png"))
    }

    @Test fun editMenuAppliesSelectiveStyleToMultipleLayersAndUndoesAsOneStep() {
        System.setProperty("am.data", File("build/paste-style-data").also { it.deleteRecursively(); it.mkdirs() }.absolutePath)
        val app = DeskAppState()
        try {
            runSkikoComposeUiTest(size = Size(1280f, 800f)) {
                app.settings.apply { onboarding = ONBOARDING_DONE; tutorialAsk = 0 }
                DeskWindow.chrome = DeskWindow.Chrome(end = 138f)
                setContent { DeskApp(app) }
                runBlocking { app.openNow(app.store.create(scene())) }
                waitUntil(timeoutMillis = 30_000) { app.engine.frame != null }
                mainClock.advanceTimeBy(800)
                val editor = app.editor!!
                runOnIdle {
                    editor.selectedId = 1
                    assertTrue(editor.copyStyle())
                    editor.deleteSelected()
                    editor.selectedId = 2
                    MultiSelect.ids = setOf(2L, 3L)
                    MultiSelect.active = true
                }
                val before = editor.scene
                onAllNodesWithContentDescription(Strings.get(R.string.desk_menu)).onFirst().performClick()
                mainClock.advanceTimeBy(300)
                onAllNodesWithText(Strings.get(R.string.history_edit), substring = false).onFirst().performMouseInput { moveTo(center) }
                mainClock.advanceTimeBy(300)
                val rows = onAllNodesWithText(Strings.get(R.string.style_selective), substring = false)
                val menuIndex = rows.fetchSemanticsNodes().withIndex().filter { it.value.boundsInRoot.left in 1f..860f }
                    .minBy { it.value.boundsInRoot.left }.index
                rows[menuIndex].performClick()
                waitUntil(timeoutMillis = 5_000) { editor.stylePasteRequest != null }
                mainClock.advanceTimeBy(300)
                onNodeWithText(Strings.get(R.string.style_deselect_all)).performClick()
                onNodeWithTag("style-group-Fill").performClick()
                onNodeWithContentDescription(Strings.get(R.string.style_expand, Strings.get(R.string.style_blending_opacity)))
                    .performScrollTo().performClick()
                onNodeWithTag("style-field-Blend-0").performScrollTo().performClick()
                if (StyleClipboard.last == null) onNodeWithText(Strings.get(R.string.style_remember)).performClick()
                shot("selective-paste-multi")
                onNodeWithText(Strings.get(R.string.style_paste_selected)).performClick()
                val after = editor.scene
                runOnIdle {
                    for (id in listOf(2L, 3L)) {
                        val layer = editor.scene.layer(id)!!
                        assertEquals("#ffff3030", layer.node.child("fillColor")!!["value"])
                        assertEquals("screen", layer.node["blending"])
                        assertEquals(before.layer(id)!!.node.child("transform"), layer.node.child("transform"))
                        assertTrue(layer.effects.isEmpty())
                    }
                    editor.undo()
                    assertEquals(before, editor.scene)
                    editor.redo()
                    assertEquals(after, editor.scene)
                    assertEquals(2, StyleClipboard.last?.choices?.size)
                    editor.undo()
                    editor.quickStylePaste(last = true)
                    assertEquals(after, editor.scene)
                }
                runBlocking { app.closeEditor() }
            }
        } finally { app.engine.close() }
    }

    @Test fun compactDialogSupportsMixedSelectionAndAdvancedTiming() {
        runSkikoComposeUiTest(size = Size(380f, 640f)) {
            val choices = listOf(
                StyleRow(StyleChoice(StyleField.Scale), StyleAvailability(1)),
                StyleRow(StyleChoice(StyleField.Rotation), StyleAvailability(1)),
                StyleRow(StyleChoice(StyleField.Font), StyleAvailability(0, StyleUnavailable.Target)),
            )
            var submitted: StyleSelection? = null
            setContent {
                SelectiveStyleDialog(choices, 1, null, { it }, {}) { selection, _ -> submitted = selection }
            }
            onNodeWithText(Strings.get(R.string.style_deselect_all)).performClick()
            onNodeWithText(Strings.get(R.string.style_paste_selected)).assertIsNotEnabled()
            onNodeWithContentDescription(Strings.get(R.string.style_expand, Strings.get(R.string.style_move_transform)))
                .performScrollTo().performClick()
            onNodeWithTag("style-field-Scale-0").performScrollTo().performClick()
            onNodeWithText(Strings.get(R.string.style_selection_count, 1, 1)).assertIsDisplayed()
            onNodeWithContentDescription(Strings.get(R.string.style_expand, Strings.get(R.string.style_text)))
                .performScrollTo().performClick()
            onNodeWithTag("style-field-Font-0").performScrollTo().assertIsNotEnabled()
            onNodeWithText(Strings.get(R.string.style_incompatible)).assertExists()
            onNodeWithText(Strings.get(R.string.style_advanced)).performScrollTo().performClick()
            onNodeWithText(Strings.get(R.string.style_relative)).performScrollTo().performClick()
            onNodeWithText(Strings.get(R.string.style_fit)).performClick()
            onNodeWithText(Strings.get(R.string.style_paste_selected)).performClick()
            assertEquals(setOf(StyleChoice(StyleField.Scale)), submitted?.choices)
            assertEquals(StyleTime.Fit, submitted?.options?.time)
        }
    }

    @Test fun theTimelineMenuSupportsCancellationAndIndividualProperties() {
        System.setProperty("am.data", File("build/paste-style-timeline").also { it.deleteRecursively(); it.mkdirs() }.absolutePath)
        val app = DeskAppState()
        val state = runBlocking { app.openNow(app.store.create(scene()))!! }
        runSkikoComposeUiTest(size = Size(1280f, 420f)) {
            setContent {
                CompositionLocalProvider(LocalWide provides true) {
                    Box(Modifier.fillMaxSize().background(Am.TimelineBg)) {
                        Timeline(state, Modifier.fillMaxSize())
                        StylePasteHost(state)
                    }
                }
            }
            runOnIdle { state.timelineZoom = 100f; state.selectedId = 1; state.copySelected(); state.selectedId = null }
            waitForIdle()
            val rows = state.scene.layers.asReversed().map { it.id }
            var at: Offset? = null
            for (y in 30..200 step 4) {
                onRoot().performMouseInput { moveTo(Offset(300f, y.toFloat())); press(); release() }
                waitForIdle()
                if (state.selectedId == rows[1]) { at = Offset(300f, y.toFloat()); break }
            }
            val row = requireNotNull(at) { "no clip row for ${rows[1]}" }
            fun openDialog() {
                onRoot().performMouseInput { moveTo(row); press(MouseButton.Secondary); release(MouseButton.Secondary) }
                waitForIdle()
                onNodeWithText(Strings.get(R.string.style_selective)).performClick()
                waitForIdle()
            }
            val before = state.scene
            openDialog()
            onNodeWithText(Strings.get(R.string.cancel)).performClick()
            assertEquals(before, state.scene)
            openDialog()
            onNodeWithText(Strings.get(R.string.style_deselect_all)).performClick()
            onNodeWithContentDescription(Strings.get(R.string.style_expand, Strings.get(R.string.style_border_shadow)))
                .performScrollTo().performClick()
            onNodeWithTag("style-field-Border-0").performScrollTo().performClick()
            onNodeWithText(Strings.get(R.string.style_paste_selected)).performClick()
            waitForIdle()
            assertTrue(state.scene.layer(rows[1])!!.node.child("border") != null)
            assertEquals("#ff3060ff", state.scene.layer(2)!!.node.child("fillColor")!!["value"])
            runOnIdle { DeskBack.back() }
        }
        app.engine.close()
    }
}
