package app.celaje.model

import kotlinx.serialization.Serializable

/** Un estado de la foto dentro de su historial, o un punto de restauración con nombre propio. */
@Serializable
data class Step(val id: Long, val label: String, val at: Long, val edit: Edit)

/** Historial de una foto: los pasos en orden, en cuál se está y los puntos que la persona guardó. */
@Serializable
data class Timeline(val steps: List<Step> = emptyList(), val now: Int = 0, val points: List<Step> = emptyList()) {
    val current get() = steps.getOrNull(now)
    val canUndo get() = now > 0
    val canRedo get() = now < steps.lastIndex
    /** Ediciones que todavía se pueden recuperar. */
    val edits get() = (steps + points).map { it.edit }

    /** Agrega un paso después del actual. Los que se habían deshecho se pierden. */
    fun push(s: Step): Timeline {
        val kept = (steps.take(now + 1) + s).takeLast(MAX_STEPS)
        return copy(steps = kept, now = kept.lastIndex)
    }

    fun move(to: Int) = copy(now = to.coerceIn(0, steps.lastIndex.coerceAtLeast(0)))

    fun keep(point: Step) = copy(points = listOf(point) + points)

    fun rename(id: Long, name: String) = copy(points = points.map { if (it.id == id) it.copy(label = name) else it })

    fun forget(id: Long) = copy(points = points.filter { it.id != id })

    /** Versión reducida para guardar en el teléfono; siempre conserva el paso actual. */
    fun trimmed(max: Int = SAVED_STEPS): Timeline {
        val from = minOf(steps.size - max, now).coerceAtLeast(0)
        return copy(steps = steps.drop(from).take(max), now = now - from)
    }

    companion object {
        const val MAX_STEPS = 100
        const val SAVED_STEPS = 40
    }
}

/** Pone en palabras qué cambió entre dos estados de una foto. */
object Changes {
    fun describe(old: Edit, new: Edit): String = when {
        new.baseFile != old.baseFile -> "Foto de base"
        new.layers != old.layers -> layers(old.layers, new.layers)
        new.masks != old.masks -> masks(old.masks, new.masks)
        new.heals != old.heals -> when {
            new.heals.size > old.heals.size -> if (new.heals.last().clone) "Clonar" else "Corregir"
            new.heals.size < old.heals.size -> "Corrección eliminada"
            else -> "Corrección ajustada"
        }
        new.crop != old.crop -> crop(old.crop, new.crop)
        new.preset != old.preset -> new.preset?.let { "Preset ${presetName(it)}" } ?: "Sin preset"
        new.presetAmount != old.presetAmount -> "Intensidad del preset"
        else -> values(old.values, new.values) ?: if (new.curves != old.curves) "Curvas" else "Ajuste"
    }

    private fun presetName(id: String) = Presets.builtIn.find { it.id == id }?.name ?: "propio"

    private fun values(old: Map<String, Float>, new: Map<String, Float>): String? {
        val keys = (old.keys + new.keys).filter { old[it] != new[it] }
        val p = keys.firstOrNull()?.let { Params.byKey[it] }
        return when {
            keys.isEmpty() -> null
            p == null -> "Ajuste"
            keys.singleOrNull() == Params.lens.key -> "Lente: ${Lens.entries[(new[p.key] ?: 0f).toInt().coerceIn(Lens.entries.indices)].label}"
            keys.all { it == Params.focus.key || it == Params.focusRange.key || it == Params.protectSubject.key } -> Params.focus.label
            keys.size == 1 -> "${p.fullLabel} ${p.format(new[p.key] ?: p.default)}"
            // El tono y la fuerza de una rueda de color se mueven juntos.
            keys.all { it.substringBeforeLast('.') == p.key.substringBeforeLast('.') && '.' in it } -> p.fullLabel.substringBefore(':')
            else -> "${keys.size} ajustes"
        }
    }

    private fun crop(a: Crop, b: Crop) = when {
        a.quarter != b.quarter -> "Girar"
        a.flipH != b.flipH || a.flipV != b.flipV -> "Voltear"
        a.angle != b.angle -> "Enderezar"
        a.perspV != b.perspV || a.perspH != b.perspH -> "Perspectiva"
        else -> "Recorte"
    }

    private fun masks(a: List<Mask>, b: List<Mask>): String {
        if (b.size > a.size) return "Máscara: ${b.first { m -> a.none { it.id == m.id } }.name}"
        if (b.size < a.size) return "Máscara eliminada: ${a.first { m -> b.none { it.id == m.id } }.name}"
        val (x, y) = a.zip(b).firstOrNull { (x, y) -> x != y } ?: return "Máscaras"
        val what = when {
            y.visible != x.visible -> if (y.visible) "mostrar" else "ocultar"
            y.name != x.name -> "nombre"
            y.invert != x.invert && y.parts == x.parts -> "invertir"
            y.parts.size > x.parts.size -> y.parts.last().let { "${it.op.word} ${it.shape.name}" }
            y.parts.size < x.parts.size -> "sin combinar"
            y.strokes != x.strokes -> "pincel"
            y.grow != x.grow -> if (y.grow > x.grow != y.flipped) "expandir" else "contraer"
            y.smooth != x.smooth -> "suavizar"
            else -> values(x.values, y.values)?.replaceFirstChar(Char::lowercase) ?: "forma"
        }
        return "${y.name}: $what"
    }

    private fun layers(a: List<Layer>, b: List<Layer>): String {
        if (b.size > a.size) return "IA: ${b.last().name}"
        if (b.size < a.size) return "Capa eliminada: ${a.first { l -> b.none { it.id == l.id } }.name}"
        val (x, y) = a.zip(b).firstOrNull { (x, y) -> x != y } ?: return "Capas"
        return "${y.name}: " + when {
            x.visible != y.visible -> if (y.visible) "mostrar" else "ocultar"
            x.opacity != y.opacity -> "opacidad ${(y.opacity * 100).toInt()}"
            else -> "máscara"
        }
    }
}
