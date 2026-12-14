package app.absentmotion.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.absentmotion.R
import app.absentmotion.audio.AUDIO_FX_TAG
import app.absentmotion.audio.MAX_AUDIO_FX
import app.absentmotion.audio.audioEffects
import app.absentmotion.audio.soundUri
import app.absentmotion.effects.EffectCatalog
import app.absentmotion.engine.FONT_WEIGHT_EFFECT
import app.absentmotion.engine.TextSpacingEffects
import app.absentmotion.fonts.FontName
import app.absentmotion.globalState
import app.absentmotion.i18n.UiText
import app.absentmotion.i18n.txt
import app.absentmotion.model.*
import java.util.Collections

internal data class PastedStyle(val scene: Scene, val layers: Int, val skipped: Int, val notes: List<UiText> = emptyList())

internal enum class StyleGroup(val label: Int) {
    Fill(R.string.style_color_fill), Border(R.string.style_border_shadow),
    Blend(R.string.style_blending_opacity), Transform(R.string.style_move_transform),
    Effects(R.string.edit_panel_effects), Text(R.string.style_text),
    Mask(R.string.style_masks), Time(R.string.style_time), Audio(R.string.style_audio),
}

internal enum class StyleField(
    val group: StyleGroup,
    val label: Int,
    val nodes: Set<String> = emptySet(),
    val attrs: Set<String> = emptySet(),
    val transform: String? = null,
) {
    Solid(StyleGroup.Fill, R.string.style_solid, setOf("fillColor"), setOf("fillType")),
    Gradient(StyleGroup.Fill, R.string.style_gradient, setOf("gradient"), setOf("fillType")),
    FillMode(StyleGroup.Fill, R.string.style_media_fill_mode, attrs = setOf("mediaFillMode")),
    Border(StyleGroup.Border, R.string.style_border, setOf("border")),
    BorderColor(StyleGroup.Border, R.string.style_border_color, setOf("border")),
    BorderWidth(StyleGroup.Border, R.string.style_border_width, setOf("border")),
    Stroke(StyleGroup.Border, R.string.style_stroke, setOf("path-stroke")),
    Shadow(StyleGroup.Border, R.string.style_shadow, setOf("shadow")),
    Opacity(StyleGroup.Blend, R.string.style_opacity, transform = "opacity"),
    Blend(StyleGroup.Blend, R.string.style_blend, attrs = setOf("blending")),
    Position(StyleGroup.Transform, R.string.style_position, transform = "location"),
    Scale(StyleGroup.Transform, R.string.style_scale, attrs = setOf("scaleLinked"), transform = "scale"),
    Rotation(StyleGroup.Transform, R.string.style_rotation, transform = "rotation"),
    Anchor(StyleGroup.Transform, R.string.style_anchor, transform = "pivot"),
    Skew(StyleGroup.Transform, R.string.style_skew, transform = "skew"),
    Tilt(StyleGroup.Transform, R.string.style_tilt, transform = "tilt"),
    CameraFov(StyleGroup.Transform, R.string.style_camera_fov, setOf("fov")),
    MotionIn(StyleGroup.Transform, R.string.style_motion_in),
    MotionOut(StyleGroup.Transform, R.string.style_motion_out),
    MotionLoop(StyleGroup.Transform, R.string.style_motion_loop),
    Effect(StyleGroup.Effects, R.string.edit_panel_effects),
    Font(StyleGroup.Text, R.string.style_font, attrs = setOf("font")),
    FontAxes(StyleGroup.Text, R.string.style_font_axes, setOf("fontAxis.")),
    TextSize(StyleGroup.Text, R.string.style_text_size, attrs = setOf("size")),
    TextAlign(StyleGroup.Text, R.string.style_text_align, attrs = setOf("align")),
    TextWrap(StyleGroup.Text, R.string.style_text_wrap, attrs = setOf("wrapWidth")),
    Clip(StyleGroup.Mask, R.string.style_clipping, attrs = setOf("clippingMask")),
    BrushMask(StyleGroup.Mask, R.string.style_brush_mask, setOf("brushMask")),
    MaskInvert(StyleGroup.Mask, R.string.style_mask_invert, setOf("brushMask")),
    Speed(StyleGroup.Time, R.string.style_speed, setOf("speedMap"), setOf("speed")),
    Remap(StyleGroup.Time, R.string.style_time_remap, setOf("timeRemap")),
    MediaLoop(StyleGroup.Time, R.string.style_media_loop, attrs = setOf("loop")),
    Volume(StyleGroup.Audio, R.string.style_volume, setOf("gain")),
    AudioEffects(StyleGroup.Audio, R.string.style_audio_effects, setOf(AUDIO_FX_TAG));

    val borderParameter: String?
        get() = when (this) {
            BorderColor -> "color"
            BorderWidth -> "size"
            else -> null
        }

    fun owns(node: XmlNode) = node.name in nodes ||
        this == FontAxes && node.name == "property" && node["name"]?.startsWith("fontAxis.") == true

    val motionSlot: MotionSlot?
        get() = when (this) {
            MotionIn -> MotionSlot.In
            MotionOut -> MotionSlot.Out
            MotionLoop -> MotionSlot.Loop
            else -> null
        }
}

internal enum class StyleTime(val label: Int) {
    Relative(R.string.style_relative), Fit(R.string.style_fit), Playhead(R.string.style_playhead),
}

internal enum class StyleEffectMode(val label: Int) {
    Selected(R.string.style_replace_selected_effects),
    Append(R.string.style_append_effects),
    Replace(R.string.style_replace_effects),
}

internal enum class StyleUnavailable(val label: Int) {
    Source(R.string.style_no_source_property), Target(R.string.style_incompatible),
    Locked(R.string.style_locked), Reference(R.string.style_reference),
    Effect(R.string.style_effect_unavailable), Transition(R.string.style_transition),
}

internal data class StyleChoice(val field: StyleField, val effect: String? = null, val occurrence: Int = 0)
internal data class StyleOptions(
    val time: StyleTime = StyleTime.Relative,
    val merge: Boolean = false,
    val effects: StyleEffectMode = StyleEffectMode.Selected,
)
internal data class StyleSelection(val choices: Set<StyleChoice>, val options: StyleOptions)
internal data class StyleAvailability(val targets: Int, val reason: StyleUnavailable? = null)
internal data class StyleRow(
    val choice: StyleChoice,
    val availability: StyleAvailability,
    val group: StyleGroup = choice.field.group,
)

internal class StyleSnapshot private constructor(
    val version: Int,
    val durationMs: Double,
    private val mediaOrigin: Double,
    private val values: Map<StyleChoice, Value>,
    private val media: Map<String, MediaDeclaration>,
) {
    private data class Value(
        val xml: XmlNode,
        val missing: StyleUnavailable?,
        val uris: Set<String> = emptySet(),
    )
    val choices: Set<StyleChoice> get() = values.keys
    val offeredChoices: Set<StyleChoice> = Collections.unmodifiableSet(
        values.filterValues { it.missing != StyleUnavailable.Source }.keys,
    )
    val uris: Set<String> = Collections.unmodifiableSet(values.values.flatMapTo(hashSetOf()) { it.uris })
    val importedFont: String? = values[StyleChoice(StyleField.Font)]?.xml?.get("font")
        ?.takeIf { FontName.parse(it).source == "imported" }

    companion object {
        const val VERSION = 1

        fun capture(source: Layer, declarations: List<MediaDeclaration>): StyleSnapshot {
            val manual = MotionSlot.entries.fold(source) { layer, slot -> layer.withoutMotionMarks(slot) }
            val visual = source.isVisualStyle
            val fill = source.kind in fillKinds
            val timed = source.hasMediaClock
            val attrs = source.node.attrs
            val transform = source.node.child("transform")
            val values = linkedMapOf<StyleChoice, Value>()
            for (field in StyleField.entries - StyleField.Effect) {
                val slot = field.motionSlot
                val record = slot?.let(source::motion)
                val borderParameter = field.borderParameter
                val props = when {
                    slot != null -> transform?.children.orEmpty().mapNotNull { track ->
                        val keys = track.children.filter { it.name == "kf" && it["gen"] == slot.xml }
                        if (keys.isEmpty()) null else track.copy(children = keys)
                    } + source.effects.filter { it["gen"] == slot.xml }
                    field.transform != null -> listOfNotNull(manual.node.child("transform")?.child(field.transform))
                    borderParameter != null -> source.node.children.filter(field::owns).map { border ->
                        XmlNode("border", children = listOfNotNull(border.child(borderParameter)))
                    }
                    field == StyleField.MaskInvert -> listOfNotNull(source.node.child("brushMask")?.let {
                        XmlNode("brushMask", it.attrs.filterKeys { key -> key == "invert" })
                    })
                    else -> source.node.children.filter(field::owns)
                }
                val supported = when (field) {
                    StyleField.Solid -> fill && source.fillType in setOf("none", "color")
                    StyleField.Gradient -> fill && source.fillType == "gradient" && props.isNotEmpty()
                    StyleField.FillMode -> source.mediaFill != null
                    StyleField.Border, StyleField.Stroke, StyleField.Shadow -> fill
                    StyleField.Blend, StyleField.Opacity, StyleField.Clip -> visual
                    StyleField.BorderColor, StyleField.BorderWidth -> fill && props.any { it.children.isNotEmpty() }
                    StyleField.Position, StyleField.Rotation, StyleField.Tilt -> source.kind != "audio"
                    StyleField.CameraFov -> source.kind == "camera"
                    StyleField.Scale, StyleField.Anchor, StyleField.Skew -> source.kind !in setOf("audio", "camera")
                    StyleField.MotionIn, StyleField.MotionOut, StyleField.MotionLoop -> visual && record != null
                    StyleField.Font, StyleField.FontAxes, StyleField.TextSize, StyleField.TextAlign, StyleField.TextWrap -> source.kind == "text"
                    StyleField.BrushMask -> source.maskable
                    StyleField.MaskInvert -> source.maskable && props.isNotEmpty()
                    StyleField.Speed, StyleField.MediaLoop -> timed
                    StyleField.Remap -> source.mediaFill?.video == true
                    StyleField.Volume, StyleField.AudioEffects -> source.soundUri != null
                    StyleField.Effect -> false
                }
                val problem = when {
                    !supported -> StyleUnavailable.Source
                    record?.transition == true -> StyleUnavailable.Transition
                    field == StyleField.AudioEffects && source.audioEffects.any { it.kind == null } -> StyleUnavailable.Effect
                    else -> null
                }
                val properties = if (slot != null && record != null) mapOf(slot.attr to record.toString())
                    else attrs.filterKeys { it in field.attrs }
                values[StyleChoice(field)] = value(XmlNode("style", properties, props), problem)
            }
            val effectCounts = mutableMapOf<String, Int>()
            for (effect in source.effects.filter { it["gen"] == null }) {
                val id = effect["id"].orEmpty()
                val index = effectCounts.getOrDefault(id, 0)
                effectCounts[id] = index + 1
                values[StyleChoice(StyleField.Effect, id, index)] = value(effect,
                    if (effect.with("hidden", null).followsBelow(source.kind == "text") && source.node["pathLayer"] != null) StyleUnavailable.Reference else null)
            }
            if (effectCounts.isEmpty()) values[StyleChoice(StyleField.Effect)] = value(XmlNode("style"), StyleUnavailable.Source)
            val uris = values.values.flatMapTo(hashSetOf()) { it.uris }
            return StyleSnapshot(VERSION, source.styleDuration, source.styleMediaOrigin,
                Collections.unmodifiableMap(values), declarations.filter { it.uri in uris }.associateBy { it.uri }
                    .mapValues { MediaDeclaration(it.value.node.detached()) })
        }

        private fun value(xml: XmlNode, problem: StyleUnavailable? = null): Value =
            Value(xml.detached(), problem ?: StyleUnavailable.Reference.takeIf { xml.hasStyleLink() }, xml.mediaUris())
    }

    private fun reason(
        choice: StyleChoice, layer: Layer, scene: Scene, catalog: EffectCatalog, groupLocked: Boolean, fontMissing: Boolean,
    ): StyleUnavailable? {
        val value = values[choice] ?: return StyleUnavailable.Source
        value.missing?.let { return it }
        if (groupLocked || layer.locked) return StyleUnavailable.Locked
        val canApply = when (choice.field) {
            StyleField.Solid, StyleField.Gradient -> layer.kind in fillKinds && layer.mediaFill == null &&
                layer.node["fillImage"] == null && layer.node["fillVideo"] == null
            StyleField.FillMode -> layer.mediaFill != null
            StyleField.Border, StyleField.Stroke, StyleField.Shadow -> layer.kind in fillKinds
            StyleField.BorderColor, StyleField.BorderWidth -> layer.kind in fillKinds && layer.node.child("border") != null
            StyleField.BrushMask -> layer.maskable
            StyleField.MaskInvert -> layer.maskable && layer.node.child("brushMask") != null
            StyleField.Opacity, StyleField.Blend -> layer.isVisualStyle
            StyleField.Clip -> layer.isVisualStyle && (value.xml["clippingMask"] != "true" ||
                scene.layers.firstOrNull()?.id != layer.id)
            StyleField.Position, StyleField.Rotation, StyleField.Tilt -> layer.kind != "audio"
            StyleField.CameraFov -> layer.kind == "camera"
            StyleField.Scale, StyleField.Anchor, StyleField.Skew -> layer.kind !in setOf("audio", "camera")
            StyleField.MotionIn, StyleField.MotionOut, StyleField.MotionLoop -> layer.isVisualStyle
            StyleField.Effect -> layer.takesEffects && layer.kind !in setOf("camera", "nullobj")
            StyleField.Font, StyleField.FontAxes, StyleField.TextSize, StyleField.TextAlign, StyleField.TextWrap -> layer.kind == "text"
            StyleField.Speed, StyleField.MediaLoop -> layer.hasMediaClock
            StyleField.Remap -> layer.mediaFill?.video == true
            StyleField.Volume, StyleField.AudioEffects -> layer.soundUri != null
        }
        if (!canApply) return StyleUnavailable.Target
        if (choice.field == StyleField.Font && fontMissing) return StyleUnavailable.Reference
        if (choice.field.motionSlot?.let { layer.motion(it)?.transition } == true) return StyleUnavailable.Transition
        if (choice.field == StyleField.Effect) {
            val definition = catalog.find(choice.effect.orEmpty()) ?: return StyleUnavailable.Effect
            if (!definition.available || layer.kind == "model" && definition.category == "3d" && definition.id != "absent.pagecurl")
                return StyleUnavailable.Effect
            if (value.xml.with("hidden", null).followsBelow(layer.kind == "text") && (layer.node["pathLayer"] != null || scene.layers.firstOrNull()?.id == layer.id))
                return StyleUnavailable.Reference
        }
        if (value.uris.any { uri -> scene.isMissing(uri) || scene.media(uri) == null &&
                (media[uri] == null || media[uri]?.node?.get("missing") == "true") })
            return StyleUnavailable.Reference
        return null
    }

    fun rows(scene: Scene, ids: Set<Long>, catalog: EffectCatalog, groupLocked: Boolean = false, fontMissing: Boolean = false): List<StyleRow> {
        val layers = scene.layers.filter { it.id in ids }
        return choices.flatMap { choice ->
            val reasons = layers.map { reason(choice, it, scene, catalog, groupLocked, fontMissing) }
            val compatible = reasons.count { it == null }
            val reason = if (compatible > 0) null else values[choice]?.missing ?: reasons.firstOrNull() ?: StyleUnavailable.Target
            val row = StyleRow(choice, StyleAvailability(compatible, reason))
            val effect = choice.effect
            val extraGroup = when {
                effect in textStyleEffects -> StyleGroup.Text
                effect in maskingEffects -> StyleGroup.Mask
                effect in shadowEffects -> StyleGroup.Border
                effect == "absent.timequant" -> StyleGroup.Time
                else -> null
            }
            if (extraGroup == null) listOf(row) else listOf(row, row.copy(group = extraGroup))
        }
    }

    fun apply(
        scene: Scene, ids: Set<Long>, at: Int, selection: StyleSelection, catalog: EffectCatalog,
        groupLocked: Boolean = false, fontMissing: Boolean = false,
    ): PastedStyle {
        if (selection.choices.isEmpty()) return PastedStyle(scene, 0, 0)
        val incoming = offeredChoices.filter { it in selection.choices }
        val requestedEffects = incoming.count { it.field == StyleField.Effect && it.effect != null }
        val firstKeys = if (selection.options.time == StyleTime.Playhead) incoming.associateWith { choice ->
            val xml = values.getValue(choice).xml
            val speedMap = xml.child("speedMap")
            if (speedMap == null) xml.firstStyleKey()
            else speedMap.keyframes.firstOrNull()?.let { key ->
                speedMap.speedClock(mediaOrigin).localMs(key.t.toDouble() / 1_000_000) / durationMs
            }
        } else emptyMap()
        val imported = hashSetOf<String>()
        val replacements = hashMapOf<Long, XmlNode>()
        var applied = 0
        var unavailable = 0
        var partial = 0
        var outside = 0
        var wideAudioChains = 0
        for (layer in scene.layers) {
            if (layer.id !in ids) continue
            val allowed = incoming.filter { choice ->
                if (reason(choice, layer, scene, catalog, groupLocked, fontMissing) != null) false
                else if (choice.field != StyleField.AudioEffects) true
                else {
                    val proposed = layer.node.pasteField(choice.field, values.getValue(choice).xml, selection.options)
                    val fits = Layer(proposed).audioEffects.sumOf { it.kind?.units ?: 0 } <= MAX_AUDIO_FX
                    if (!fits) wideAudioChains++
                    fits
                }
            }
            if (allowed.isEmpty()) { unavailable++; continue }
            if (allowed.size < incoming.size) partial++
            applied++
            val firstKey = allowed.mapNotNull(firstKeys::get).minOrNull() ?: 0.0
            var node = layer.node
            val effects = linkedMapOf<StyleChoice, XmlNode>()
            for (choice in allowed) {
                val value = values.getValue(choice)
                val field = choice.field
                val pasted = value.xml.retime(durationMs, mediaOrigin, layer, at, selection.options.time, field.motionSlot, firstKey)
                if (pasted.hasOutsideKeys()) outside++
                imported += value.uris
                val transform = field.transform
                val slot = field.motionSlot
                node = when {
                    field == StyleField.Effect -> node.also { effects[choice] = pasted }
                    slot != null -> node.pasteMotion(layer, slot, pasted)
                    transform != null -> node.pasteField(field, pasted, selection.options)
                        .pasteTransform(transform, pasted.children.firstOrNull(), selection.options.merge)
                    else -> node.pasteField(field, pasted, selection.options)
                }
            }
            if (effects.isNotEmpty()) {
                val mode = if (selection.options.effects == StyleEffectMode.Replace && effects.size < requestedEffects)
                    StyleEffectMode.Selected else selection.options.effects
                node = node.withStyleEffects(effects, mode)
            }
            if (node != layer.node) replacements[layer.id] = node
        }
        val changed = if (replacements.isEmpty()) scene else Scene(scene.node.copy(children = scene.node.children.map {
            if (it.name in Scene.LAYER_TAGS) replacements[it["id"]?.toLongOrNull()] ?: it else it
        }))
        val result = imported.fold(changed) { s, uri -> if (s.media(uri) == null) media[uri]?.let(s::withMedia) ?: s else s }
        val notes = buildList {
            if (partial > 0) add(txt(R.string.style_partial_targets, partial))
            if (outside > 0) add(txt(R.string.style_keys_outside))
            if (wideAudioChains > 0) add(txt(R.string.style_audio_limit, wideAudioChains))
        }
        return PastedStyle(result, applied, unavailable + ids.count { scene.layer(it) == null }, notes)
    }
}

private val textStyleEffects = TextSpacingEffects + setOf(
    FONT_WEIGHT_EFFECT, "absent.textprogress", "absent.texttransform", "absent.textshake",
    "absent.textrandomizer", "absent.textpath",
)
private val maskingEffects = setOf("absent.crop", "absent.maskblur", "absent.mattechoker", "absent.solidmatte", "absent.differencematte")
private val loopRates = setOf("frequency", "freq", "rpm", "speed")
private val shadowEffects = setOf("absent.dropshadow", "absent.longshadow", "absent.radialshadow")
private val fillKinds = setOf("shape", "text", "drawing")
private val Layer.isVisualStyle get() = canAnimate || kind == "embedScene"
private val Layer.hasMediaClock get() = kind == "audio" || mediaFill?.video == true
private val Layer.styleDuration get() = (endTime.toDouble() - startTime).coerceAtLeast(1.0)
private val Layer.styleMediaOrigin get() = node["inTime"]?.toDoubleOrNull()?.takeIf(Double::isFinite) ?: 0.0

private fun XmlNode.detached(): XmlNode = copy(
    attrs = Collections.unmodifiableMap(LinkedHashMap(attrs)),
    children = Collections.unmodifiableList(children.map { it.detached() }),
)

private fun XmlNode.hasStyleLink(): Boolean = name in setOf("valueLink", "facepath", "stabpath") ||
    this["pathLayer"] != null || children.any { it.hasStyleLink() }

private fun XmlNode.hasOutsideKeys(): Boolean {
    if (name == "speedMap") return false
    return name == "kf" && (this["t"]?.toDoubleOrNull()?.let { it < 0 || it > 1 } == true) ||
        children.any { it.hasOutsideKeys() }
}

private fun XmlNode.firstStyleKey(): Double? = when (name) {
    "speedMap" -> null
    "kf" -> styleKeyTime()
    else -> children.mapNotNull { it.firstStyleKey() }.minOrNull()
}

private fun XmlNode.styleKeyTime(): Double? = (this["t"]?.toDoubleOrNull() ?: 0.0).takeIf(Double::isFinite)

private fun XmlNode.speedClock(origin: Double) = VideoTiming(
    Layer(XmlNode("shape", mapOf("inTime" to origin.toString()), listOf(this))),
)

private fun XmlNode.retime(
    sourceLength: Double, origin: Double, target: Layer, at: Int, mode: StyleTime, slot: MotionSlot?, firstKey: Double,
): XmlNode {
    val fit = target.styleDuration / sourceLength
    val scale = if (mode == StyleTime.Fit) 1.0 else 1.0 / fit
    val record = slot?.let { MotionRecord.parse(this[it.attr]) }
    val fittedMotion = record?.takeIf { mode == StyleTime.Fit }?.copy(ms = (record.ms * fit).toInt().coerceAtLeast(1))
    val start = if (mode == StyleTime.Playhead) ((at.toDouble() - target.startTime) / target.styleDuration) -
        firstKey * scale else 0.0
    fun visit(n: XmlNode): XmlNode {
        val attrs = LinkedHashMap(n.attrs)
        if (n.name == "kf") {
            val t = n.styleKeyTime()
            if (t != null && (scale != 1.0 || start != 0.0)) attrs["t"] = (start + t * scale).toString()
        }
        n["loopPause"]?.toDoubleOrNull()?.takeIf(Double::isFinite)?.let {
            if (scale != 1.0) attrs["loopPause"] = (it * scale).toString()
        }
        if (n.name == "speedMap") {
            // Speed-map keys are on the source-media clock (one million units per millisecond).
            val clockScale = if (mode == StyleTime.Fit) target.styleDuration / sourceLength else 1.0
            val first = n.keyframes.firstOrNull()?.t?.toDouble()?.div(1_000_000) ?: origin
            val offset = if (mode == StyleTime.Playhead && n.keyframes.isNotEmpty()) {
                val timing = n.speedClock(origin)
                first - timing.mediaMs(firstKey * sourceLength - (at.toDouble() - target.startTime))
            } else (first - origin) * clockScale
            return n.copy(attrs = attrs, children = n.children.map { child ->
                val t = child.styleKeyTime()
                if (child.name == "kf" && t != null) child.detached().with("t",
                    ((target.styleMediaOrigin + offset + (t / 1_000_000 - first) * clockScale) * 1_000_000).toString())
                else child.detached()
            })
        }
        if (slot != null && fittedMotion != null) {
            if (n === this) attrs[slot.attr] = fittedMotion.toString()
            if (slot == MotionSlot.Loop && n.name == "property" && n["name"] in loopRates) {
                n["value"]?.toDoubleOrNull()?.takeIf(Double::isFinite)?.let { rate ->
                    attrs["value"] = (rate * record.ms / fittedMotion.ms).toString()
                }
            }
        }
        return n.copy(attrs = attrs, children = n.children.map(::visit))
    }
    return visit(this)
}

private fun XmlNode.pasteTransform(name: String, source: XmlNode?, merge: Boolean): XmlNode {
    val transform = child("transform")
    val own = transform?.child(name)
    val generated = own?.children.orEmpty().filter { it.name == "kf" && it["gen"] != null }
    val base = own?.copy(children = own.children - generated.toSet())
    val pasted = pasteTrack(base, source, merge)
    val track = if (generated.isEmpty()) pasted else (pasted ?: XmlNode(name)).let {
        val baseKeys = it.keyframes.mapTo(hashSetOf()) { key -> key.t }
        val keep = if (baseKeys.isNotEmpty()) generated.filterNot { key -> key["t"]?.toFloatOrNull() in baseKeys }
            else retargetGenerated(generated, name, it["value"])
        it.copy(children = it.children + keep)
    }
    if (track == own) return this
    return withChild("transform", (transform ?: XmlNode("transform")).withChild(name, track))
}

private fun retargetGenerated(keys: List<XmlNode>, property: String, base: String?): List<XmlNode> {
    val defaults = when (property) {
        "location", "pivot" -> floatArrayOf(0f, 0f, 0f)
        "scale" -> floatArrayOf(1f, 1f)
        "skew", "tilt" -> floatArrayOf(0f, 0f)
        "opacity" -> floatArrayOf(1f)
        else -> floatArrayOf(0f)
    }
    val target = floats(base, defaults)
    val slots = keys.groupBy { it["gen"] }
    val rests = slots.mapValues { (slot, stack) ->
        val ordered = stack.sortedBy { it["t"]?.toFloatOrNull() ?: 0f }
        val rest = if (slot == MotionSlot.Out.xml) ordered.first() else ordered.last()
        floats(rest["v"], defaults)
    }
    return keys.map { key ->
        val rest = rests.getValue(key["gen"])
        val values = floats(key["v"], defaults)
        for (i in values.indices) {
            val old = rest.getOrElse(i) { 0f }
            val new = target.getOrElse(i) { old }
            values[i] = if ((property == "opacity" || property == "scale") && old != 0f) values[i] * new / old
                else values[i] - old + new
        }
        key.with("v", formatFloats(values))
    }
}

private fun XmlNode.pasteMotion(target: Layer, slot: MotionSlot, source: XmlNode): XmlNode {
    val original = target.copy(node = this).withoutMotionMarks(slot).node
    var transform = original.child("transform")
    for (track in source.children.filterNot { it.name == "effect" }) {
        val container = transform ?: XmlNode("transform")
        val current = container.child(track.name)
        transform = container.withChild(track.name, if (current == null) track else current.copy(children = current.children + track.children))
    }
    val children = original.children + source.children.filter { it.name == "effect" }
    return original.copy(children = children).with(slot.attr, source[slot.attr]).let {
        if (transform == null) it else it.withChild("transform", transform)
    }
}

private fun XmlNode.withStyleEffects(incoming: Map<StyleChoice, XmlNode>, mode: StyleEffectMode): XmlNode {
    val kept = when (mode) {
        StyleEffectMode.Append -> children
        StyleEffectMode.Replace -> children.filterNot { it.name == "effect" && it["gen"] == null }
        StyleEffectMode.Selected -> {
            val effects = incoming.toMutableMap()
            val occurrences = hashMapOf<String, Int>()
            val matched = children.map { effect ->
                if (effect.name != "effect" || effect["gen"] != null) effect
                else {
                    val id = effect["id"].orEmpty()
                    val index = occurrences.getOrDefault(id, 0)
                    occurrences[id] = index + 1
                    effects.remove(StyleChoice(StyleField.Effect, id, index)) ?: effect
                }
            }
            return copy(children = matched + effects.values)
        }
    }
    return copy(children = kept + incoming.values)
}

private fun XmlNode.pasteField(field: StyleField, source: XmlNode, options: StyleOptions): XmlNode {
    var out = this
    for (attr in field.attrs) if (!options.merge || source[attr] != null) out = out.with(attr, source[attr])
    if (field.transform != null) return out
    val own = children.filter(field::owns)
    val incoming = source.children
    field.borderParameter?.let { name ->
        var index = 0
        val updated = children.map { border ->
            if (!field.owns(border)) border
            else {
                val next = incoming.getOrNull(index++)?.child(name)
                if (next == null) border else border.withChild(name, pasteTrack(border.child(name), next, options.merge))
            }
        }
        return out.copy(children = updated)
    }
    if (field == StyleField.MaskInvert) {
        val mask = own.firstOrNull() ?: return out
        return out.withChild("brushMask", mask.with("invert", incoming.firstOrNull()?.get("invert")))
    }
    val next = when {
        field == StyleField.AudioEffects && options.effects == StyleEffectMode.Append -> {
            val chain = incoming.firstOrNull()
            if (chain == null) own else listOf(chain.copy(children = own.firstOrNull()?.children.orEmpty() + chain.children))
        }
        field == StyleField.AudioEffects && options.merge -> mergeNodes(own, incoming)
        !options.merge -> incoming
        field == StyleField.FontAxes -> mergeNodes(own, incoming)
        else -> own.indices.mapNotNull { index -> pasteTrack(own[index], incoming.getOrNull(index), true) } + incoming.drop(own.size)
    }
    return if (own == next) out else out.copy(children = out.children.filterNot(field::owns) + next)
}

private fun mergeNodes(own: List<XmlNode>, source: List<XmlNode>): List<XmlNode> {
    fun signature(n: XmlNode) = Triple(n.name, n["name"] ?: n["key"] ?: n["type"], if (n.name == "kf") n["t"]?.toFloatOrNull() else null)
    val incoming = source.groupBy(::signature).mapValues { (_, nodes) -> ArrayDeque(nodes) }
    val combined = own.map { old ->
        val next = incoming[signature(old)]?.removeFirstOrNull()
        if (old.name == "kf") next ?: old else pasteTrack(old, next, true) ?: old
    }
    return combined + incoming.values.flatten()
}

private fun pasteTrack(own: XmlNode?, source: XmlNode?, merge: Boolean): XmlNode? {
    if (!merge || own == null) return source
    if (source == null) return own
    return source.copy(attrs = own.attrs + source.attrs, children = mergeNodes(own.children, source.children))
}

internal object StyleClipboard {
    private var explicit by globalState { mutableStateOf<StyleSnapshot?>(null) }
    private var layerStyle by globalState { mutableStateOf<StyleSnapshot?>(null) }
    var last by globalState { mutableStateOf<StyleSelection?>(null) }
        private set

    val style: StyleSnapshot? get() = explicit ?: layerStyle

    fun copy(style: StyleSnapshot) { explicit = style }
    fun copiedLayer(style: StyleSnapshot?) { layerStyle = style }
    fun remember(selection: StyleSelection) {
        last = selection.copy(choices = Collections.unmodifiableSet(selection.choices.toSet()))
    }
}

internal data class StylePasteRequest(val snapshot: StyleSnapshot, val ids: Set<Long>, val path: List<Long>)

internal val EditorState.canPasteStyle get() = StyleClipboard.style != null && chosenLayers.isNotEmpty()
internal val EditorState.styleGroupLocked get() = groupPath.indices.any {
    project.focused(groupPath.take(it))?.layer(groupPath[it])?.locked == true
}

internal fun EditorState.copyStyle(): Boolean {
    val source = chosenLayers.singleOrNull() ?: return false
    StyleClipboard.copy(StyleSnapshot.capture(source, scene.media))
    return true
}

internal fun EditorState.openStylePaste() {
    val snapshot = StyleClipboard.style ?: return
    val ids = chosenLayers.mapTo(linkedSetOf()) { it.id }
    if (ids.isNotEmpty()) stylePasteRequest = StylePasteRequest(snapshot, ids, groupPath.toList())
}

internal fun EditorState.styleFontMissing(snapshot: StyleSnapshot): Boolean =
    snapshot.importedFont?.let { font -> engine.fonts?.let { it.localFile(font) == null } } == true

internal fun EditorState.applyStylePaste(request: StylePasteRequest, selection: StyleSelection): PastedStyle? {
    if (lookOnly || request.path != groupPath || selection.choices.isEmpty()) return null
    playing = false
    endGesture()
    var result: PastedStyle? = null
    edit { current ->
        request.snapshot.apply(current, request.ids, sampleMs, selection, engine.effects.value, styleGroupLocked, styleFontMissing(request.snapshot))
            .also { result = it }.scene
    }
    return result
}

internal fun EditorState.quickStylePaste(last: Boolean = false): PastedStyle? {
    val snapshot = StyleClipboard.style ?: return null
    val selection = if (last) StyleClipboard.last ?: return null else StyleSelection(
        snapshot.offeredChoices - setOf(StyleChoice(StyleField.BorderColor), StyleChoice(StyleField.BorderWidth), StyleChoice(StyleField.MaskInvert)),
        StyleOptions(effects = StyleEffectMode.Replace),
    )
    return applyStylePaste(StylePasteRequest(snapshot, chosenLayers.mapTo(linkedSetOf()) { it.id }, groupPath), selection)
}
