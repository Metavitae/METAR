package com.metavitae.metar

/** every sentence the player reads, English and Spanish (chosen on first open) */
object Words {
    var lang = "en"
    private fun t(en: String, es: String) = if (lang == "es") es else en

    val tagline get() = t("Metal models in AR", "Modelos de metal en RA")
    val kits get() = t("Kits", "Kits")
    fun parts(n: Int) = t("$n parts", "$n piezas")
    val start get() = t("Start", "Empezar")
    val resume get() = t("Continue", "Continuar")
    val again get() = t("Start over", "Empezar de nuevo")
    val restartAsk get() = t("Start this kit over from the first step?", "¿Empezar este kit de nuevo desde el primer paso?")
    val keepBuilding get() = t("Keep building", "Seguir armando")
    val built get() = t("Built", "Construido")
    fun stepOf(i: Int, n: Int) = t("Step $i of $n", "Paso $i de $n")
    val language get() = t("Español", "English")

    val photo get() = t("Point at a spot on your table with some pattern (a placemat, a book, wood grain) and take a photo. Your model will stand there.",
        "Apunta a un lugar de tu mesa con algo de dibujo (un mantel, un libro, la veta de la madera) y toma una foto. Tu modelo estará ahí.")
    val findTable get() = t("Move the phone slowly over your table for a moment, so METAR can see it.", "Mueve el teléfono despacio sobre tu mesa un momento, para que METAR la vea.")
    val takePhoto get() = t("Take photo", "Tomar foto")
    val seeking get() = t("Hold steady. Finding your spot…", "Quieto un momento. Buscando tu lugar…")
    val tooPlain get() = t("That spot is too plain to hold on to. Try one with more pattern.", "Ese lugar es demasiado liso para fijarse. Prueba uno con más dibujo.")
    val tryAgain get() = t("Try again", "Otra vez")
    val notFound get() = t("Can't find your spot yet. Move the phone slowly over it, or stand the model straight on the table.",
        "Aún no encuentro tu lugar. Mueve el teléfono despacio sobre él, o pon el modelo directamente en la mesa.")
    val photoAgain get() = t("New photo", "Otra foto")
    val useTable get() = t("Use the table", "Usar la mesa")
    val plane get() = t("Move the phone slowly over the table, then tap where the model should stand.",
        "Mueve el teléfono despacio sobre la mesa y toca donde quieres el modelo.")
    val size get() = t("Pinch to set the size.", "Pellizca para elegir el tamaño.")
    val startBuilding get() = t("Start building", "Empezar a construir")
    val lost get() = t("Lost the table for a moment. Point back at your spot.", "Perdí la mesa un momento. Vuelve a apuntar a tu lugar.")
    val freeze get() = t("Freeze", "Congelar")
    val live get() = t("Live", "En vivo")
    val finished get() = t("Finished.", "Terminado.")
    val switchOn get() = t("Turn off", "Apagar")
    val switchOff get() = t("Turn on", "Encender")
    fun finishedKit(name: String, parts: Int, joints: Int, pins: Int) = t(
        "$name is finished.\n$parts parts · $joints joints that hold by themselves · $pins ${if (pins == 1) "pin" else "pins"}.\nTurn it on.",
        "$name está terminado.\n$parts piezas · $joints uniones que se sostienen solas · $pins ${if (pins == 1) "pasador" else "pasadores"}.\nEnciéndelo.")
    val place get() = t("Place", "Coloca")
    fun screws(n: Int) = t(if (n == 1) "Push the pin home: press and hold" else "Push $n pins home: press and hold each",
        if (n == 1) "Mete el pasador: mantén pulsado" else "Mete $n pasadores: mantén pulsado cada uno")
    fun presses(n: Int) = t(if (n == 1) "Press the part home: hold the glowing part" else "Press $n parts home: hold each glowing part",
        if (n == 1) "Encaja la pieza: mantén pulsada la pieza que brilla" else "Encaja $n piezas: mantén pulsada cada pieza que brilla")
    fun snaps(n: Int) = t(if (n == 1) "1 joint slots together by itself" else "$n joints slot together by themselves",
        if (n == 1) "1 unión encaja sola" else "$n uniones encajan solas")
    fun tabs(n: Int) = t(if (n == 1) "Fold or twist the tab: hold the glowing part" else "Fold $n tabs: hold each glowing part",
        if (n == 1) "Dobla la pestaña: mantén pulsado" else "Dobla $n pestañas: mantén pulsado cada una")
    val noAr get() = t("METAR needs Google Play Services for AR on this phone.", "METAR necesita los Servicios de Google Play para RA en este teléfono.")
    val needCamera get() = t("METAR needs the camera to show your table.", "METAR necesita la cámara para mostrar tu mesa.")
    val family: Map<String, Pair<String, String>> = mapOf("real" to ("Machines" to "Máquinas"), "insects" to ("Insects" to "Insectos"),
        "structures" to ("Structures" to "Estructuras"), "animals" to ("Animals" to "Animales"), "historical" to ("Historical" to "Históricos"), "flight" to ("Flight" to "Aviación"))
    fun familyOf(k: String) = family[k]?.let { t(it.first, it.second) } ?: k
}
