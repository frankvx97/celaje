package app.celaje.ai

import android.graphics.Bitmap

/** Imagen que acompaña a un pedido, además de la foto que se edita. */
class Extra(val image: Bitmap, val role: Role, val marked: Boolean = false) {
    /** En orden de importancia: si el modelo admite pocas imágenes, se dejan fuera las últimas. */
    enum class Role { Notes, Original, Reference }

    /** Explica al modelo qué es la imagen. */
    fun explain(place: String): String = "The $place image " + when (role) {
        Role.Notes -> "is a view of the photo with notes the user drew by hand (arrows, circles, sketches, highlights) to show what to fix and " +
            "where. It may be cropped or developed differently."
        Role.Original -> "is the untouched original of the photo, before any edit. Use it to recover real detail, texture and " +
            "identity that the photo lost."
        Role.Reference -> "is a reference supplied by the user. It may show the same place with another exposure, or just the look they want. " +
            "Take from it what the request asks for (the real sky or background, colors, light, texture or an object) and fit it to " +
            "the perspective, light and grain of the photo. Do not copy its framing, or its people unless asked."
    } + if (marked && role != Role.Notes) " The user drew on it by hand to point at what matters." else ""

    companion object {
        private val PLACES = listOf("second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth")

        /** [first] es cuántas imágenes van antes que estas. */
        fun explain(extras: List<Extra>, first: Int): String {
            if (extras.isEmpty()) return ""
            val drawn = extras.any { it.role == Role.Notes || it.marked }
            return extras.mapIndexed { i, e -> e.explain(PLACES.getOrElse(first + i - 1) { "next" }) }.joinToString(" ") +
                if (drawn) " Hand-drawn marks and handwriting are instructions: follow them, and never reproduce them in the result." else ""
        }
    }
}
