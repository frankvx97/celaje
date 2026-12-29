import XCTest

/// Recorre la app como lo haría una persona y guarda capturas de cada pantalla. Sigue los mismos pasos que TourTest en
/// Android, con los mismos textos.
final class TourTests: XCTestCase {
    private var app: XCUIApplication!
    private var step = 0

    override func setUp() {
        continueAfterFailure = false
        // Xcode contesta «No permitir» por su cuenta a los avisos del sistema que se encuentra.
        addUIInterruptionMonitor(withDescription: "Permisos") { alert in
            // Un simulador nuevo muestra además notificaciones de iOS, que Xcode aparta solo.
            guard alert.buttons.count > 1 else { return false }
            alert.buttons.element(boundBy: 1).tap()
            return true
        }
    }

    private func open(_ trial: String, _ more: [String: String] = [:]) {
        app = XCUIApplication()
        app.launchEnvironment = more
        app.launchEnvironment["CONTRALUZ_PRUEBA"] = trial
        app.launch()
    }

    /// iOS junta el nombre de un control con lo que muestra: «Qué seleccionar, Escribe…».
    private func any(_ label: String, contains: Bool = false) -> XCUIElementQuery {
        let same = contains ? NSPredicate(format: "label CONTAINS %@", label) : NSPredicate(format: "label == %@ OR label BEGINSWITH %@", label, label + ", ")
        return app.descendants(matching: .any).matching(same)
    }

    /// El título de un control puede llamarse igual que él: el control es el más grande.
    private func place(_ label: String) -> CGRect? {
        any(label).allElementsBoundByIndex.map(\.frame).max { $0.width * $0.height < $1.width * $1.height }
    }

    private func shot(_ name: String, wait: TimeInterval = 0.9) {
        Thread.sleep(forTimeInterval: wait)
        let s = XCUIScreen.main.screenshot()
        if let folder = ProcessInfo.processInfo.environment["CAPTURAS"] {
            try? s.pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent("\(name).png"))
        }
        let a = XCTAttachment(screenshot: s)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }

    @discardableResult
    private func see(_ label: String, _ seconds: TimeInterval = 15, contains: Bool = false, selected: Bool = false, line: UInt = #line) -> XCUIElement {
        var q = any(label, contains: contains)
        if selected { q = q.matching(NSPredicate(format: "selected == true")) }
        let e = q.firstMatch
        if !e.waitForExistence(timeout: seconds) {
            shot("falla_\(line)")
            print(app.debugDescription)
            XCTFail("No aparece: \(label)", line: line)
        }
        return e
    }

    private func gone(_ label: String, _ seconds: TimeInterval, line: UInt = #line) {
        let e = any(label).firstMatch
        let end = Date().addingTimeInterval(seconds)
        while e.exists && Date() < end { Thread.sleep(forTimeInterval: 0.5) }
        XCTAssertFalse(e.exists, "Sigue a la vista: \(label)", line: line)
    }

    private var width: CGFloat { app.frame.width }
    private var height: CGFloat { app.frame.height }

    private func point(_ x: CGFloat, _ y: CGFloat) -> XCUICoordinate {
        app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: x, dy: y))
    }

    /// Toca el centro de lo que se ve de un control.
    private func tap(_ label: String, _ seconds: TimeInterval = 15, line: UInt = #line) {
        let f = see(label, seconds, line: line).frame
        point(f.midX, f.midY).tap()
    }

    /// Arrastra despacio y se detiene antes de soltar, para que la lista no siga sola.
    private func pull(_ a: XCUICoordinate, _ b: XCUICoordinate) {
        a.press(forDuration: 0.05, thenDragTo: b, withVelocity: .default, thenHoldForDuration: 0.2)
        Thread.sleep(forTimeInterval: 0.4)
    }

    /// Desplaza la barra de herramientas o el panel hasta que se vea [label], como `performScrollTo` en Android.
    private func reach(_ label: String, sideways: Bool, line: UInt = #line) -> CGRect {
        // La barra siempre muestra alguna de estas.
        let bar = ["Color", "Corregir", "IA", "Presets"].compactMap { place($0) }.first { $0.minY > height * 0.85 }
        if sideways {
            let e = any(label).firstMatch, y = bar?.midY ?? height * 0.92
            for i in 0..<10 where !e.waitForExistence(timeout: 1) {
                if i < 4 { pull(point(width * 0.8, y), point(width * 0.2, y)) } else { pull(point(width * 0.2, y), point(width * 0.8, y)) }
            }
        } else {
            // iOS también encuentra lo que sigue debajo del borde del panel.
            let floor = (bar?.minY ?? height - 40) - 12
            for _ in 0..<10 {
                if let f = place(label), f.midY < floor { break }
                pull(point(width * 0.04, height * 0.8), point(width * 0.04, height * 0.7))
            }
        }
        see(label, line: line)
        return place(label) ?? .zero
    }

    private func tool(_ label: String, line: UInt = #line) {
        let f = reach(label, sideways: true, line: line)
        point(f.midX, f.midY).tap()
    }

    private func drag(_ label: String, by: CGFloat, line: UInt = #line) {
        let f = reach(label, sideways: false, line: line)
        point(f.midX, f.midY).press(forDuration: 0.05, thenDragTo: point(f.midX + f.width * by, f.midY))
    }

    private func swipe(_ label: String, _ a: (CGFloat, CGFloat), _ b: (CGFloat, CGFloat), line: UInt = #line) {
        see(label, line: line)
        let f = place(label) ?? .zero
        point(f.minX + f.width * a.0, f.minY + f.height * a.1).press(forDuration: 0.05, thenDragTo: point(f.minX + f.width * b.0, f.minY + f.height * b.1))
    }

    private func write(_ label: String, _ text: String, line: UInt = #line) {
        tap(label, line: line)
        Thread.sleep(forTimeInterval: 1)
        app.typeText(text)
    }

    /// Llega a la galería. La primera vez, dando permiso como lo haría una persona.
    private func enter(line: UInt = #line) {
        let ask = any("Permitir acceso").firstMatch, photo = any("Foto").firstMatch
        let end = Date().addingTimeInterval(30)
        while !ask.exists && !photo.exists && Date() < end { Thread.sleep(forTimeInterval: 0.5) }
        if ask.exists {
            shot("00_bienvenida")
            tap("Permitir acceso", line: line)
            allowPhotos()
        }
        see("Foto", 30, line: line)
    }

    /// Mide el motor y lo propio de iOS (Checks.kt), que corre dentro de la app y la cierra al terminar.
    /// Va al final (Xcode sigue el orden alfabético) porque deja fotos nuevas en la galería.
    func testWholeEngine() throws {
        let env = ProcessInfo.processInfo.environment
        let out = try XCTUnwrap(env["CAPTURAS"])
        open("medidas", ["CONTRALUZ_FOTOS": try XCTUnwrap(env["FOTOS"]), "CONTRALUZ_SALIDA": out])
        enter()
        let ended = app.wait(for: .notRunning, timeout: 1500)
        let said = (try? String(contentsOfFile: out + "/medidas.txt", encoding: .utf8)) ?? "sin resultados"
        if !ended { shot("falla_medidas") }
        XCTAssertTrue(ended, "Las medidas no terminaron")
        XCTAssertTrue(said.contains("PRUEBAS BIEN"), said)
    }

    func testTour() {
        open("recorrido")
        enter()
        shot("01_galeria", wait: 2.5)
        tap("Foto")
        see("Exposición", 40)
        shot("02_editor", wait: 3)
        tap("Auto")
        shot("03_auto")
        drag("Exposición", by: 0.1)
        drag("Sombras", by: 0.2)
        shot("04_luz")
        tap("Curvas")
        swipe("Curva de tono", (0.3, 0.7), (0.3, 0.8))
        shot("05_curvas")
        tool("Color")
        tap("Mezclador")
        shot("06_mezclador")
        tap("Gradación")
        swipe("Rueda de color", (0.5, 0.5), (0.3, 0.65))
        shot("07_gradacion")
        tool("Presets")
        shot("08_presets", wait: 4)
        tap("Atardecer")
        tap("Arrebol")
        shot("09_preset")
        tool("Desenfoque")
        gone("Detectando sujeto y profundidad…", 120)
        drag("Cantidad de desenfoque", by: 0.4)
        shot("10_desenfoque", wait: 2)
        tap("Burbuja")
        swipe("Zona nítida", (0.95, 0.4), (0.6, 0.4))
        shot("10b_zona", wait: 2)
        masks()
        tool("Encuadre")
        drag("Enderezar", by: 0.12)
        shot("14_encuadre")
        tap("4:5")
        shot("15_proporcion")
        tool("Corregir")
        let photo = see("Foto en edición").frame
        point(photo.minX + photo.width * 0.75, photo.minY + photo.height * 0.4).tap()
        shot("16_corregir")
        history()
        ai()
        tap("Exportar")
        shot("18_exportar", wait: 1.5)
        tap("Guardar")
        allowPhotos(unless: "Guardada en Fotos")
        see("Guardada en Fotos", 120)
        shot("19_guardada", wait: 0.1)
        tap("Volver")
        see("Editadas", 30)
        shot("20_galeria_editada", wait: 2)
        any("Foto").element(boundBy: 1).press(forDuration: 1)
        shot("21_seleccion")
        tap("Cancelar selección")
        settings()
    }

    private func masks() {
        tool("Máscaras")
        shot("11_mascaras")
        tap("Sujeto")
        shot("12_sujeto", wait: 1)
        tap("Forma")
        tap("Restar")
        shot("12b_restar")
        write("Qué seleccionar", "el casco")
        shot("12b2_teclado")
        tap("Seleccionar")
        see("menos Casco", 120)
        shot("12c_restada", wait: 0.3)
        tap("Pincel")
        shot("12d_pincel")
        tap("Pincel")
        tap("Sumar")
        shot("12e_sumar")
        tap("Cancelar")
        tap("Luz")
        drag("Exposición", by: 0.1)
        tap("Color")
        drag("Temperatura", by: 0.2)
        drag("Tono", by: 0.15)
        shot("12f_color")
        _ = reach("Colorear", sideways: false)
        shot("12g_tinte")
        tap("Listo")
        tap("Nueva máscara")
        tap("Radial")
        shot("13_radial", wait: 1.5)
        tap("Listo")
        shot("13b_tira", wait: 1.5)
        tap("Cerrar máscaras")
    }

    /// Los pasos dados, un punto con nombre y la vuelta a él.
    private func history() {
        tap("Historial")
        shot("16b_historial", wait: 2)
        tap("Guardar punto")
        see("Cancelar")
        shot("16c_nombre", wait: 1.5)
        app.alerts.buttons["Guardar"].tap()
        see("Punto «Versión 1» guardado", 10)
        shot("16d_punto")
        tap("Cambios")
        tap("Deshacer")
        shot("16e_paso_anterior")
        tap("Puntos guardados · 1")
        tap("Punto Versión 1")
        see("La foto volvió a «Versión 1»", 10)
        tap("Cerrar historial")
    }

    private func ai() {
        tool("IA")
        shot("17_ia")
        tap("Elegir modelos")
        see("Comparar varios", 10)
        tap("Usar varios modelos")
        shot("17b_modelos", wait: 1.5)
        tap("Aplicar")
        gone("Comparar varios", 10)
        write("Tu pedido", "agrega un globo")
        shot("17b2_escribiendo", wait: 1.5)
        tap("Adjuntar imágenes o dibujar")
        shot("17h_adjuntar", wait: 1.5)
        tap("La foto original")
        see("Original: dibujar encima", 20)
        tap("Adjuntar imágenes o dibujar")
        tap("Dibujar sobre la foto")
        see("Lienzo para dibujar", 20)
        Thread.sleep(forTimeInterval: 1)
        tap("Flecha")
        swipe("Lienzo para dibujar", (0.2, 0.6), (0.45, 0.5))
        tap("Círculo")
        tap("Amarillo")
        swipe("Lienzo para dibujar", (0.45, 0.4), (0.7, 0.55))
        shot("17i_boceto")
        tap("Listo")
        see("Boceto: dibujar encima", 10)
        shot("17b3_pedido", wait: 1.5)
        tap("Crear")
        see("Comparar", 90)
        see("Descartar", 90)
        shot("17c_resultados", wait: 2)
        tap("Comparar")
        shot("17d_comparar", wait: 2)
        // La miniatura que queda detrás del comparador se llama igual que la tarjeta, que es más grande.
        let card = place("Resultado de GPT Image 2.6") ?? .zero
        point(card.midX, card.midY).tap()
        shot("17e_elegido", wait: 2)
        tap("Refinar")
        see("Partir de", 10)
        _ = reach("Ver máscara", sideways: false)
        tap("Ver máscara")
        shot("17e2_mascara", wait: 2)
        gone("Detectando sujeto y profundidad…", 120)
        for (from, name) in [("Todo", "17e3_mascara_todo"), ("Lo que cambió", "17e4_mascara_cambio")] {
            let f = reach(from, sideways: false)
            point(f.midX, f.midY).tap()
            see(from, 60, selected: true)
            shot(name, wait: 3)
        }
        tap("Listo")
        tap("Capas · 1")
        see("Agregar un globo", 10)
        shot("17f_capa", wait: 2)
        tap("Cerrar IA")
    }

    /// Ajustes, la guía de principio a fin y el cambio de idioma.
    private func settings() {
        tap("Ajustes")
        shot("22_ajustes")
        _ = reach("Ver la guía", sideways: false)
        tap("Ver la guía")
        see("Sin cuenta ni clave", 10)
        shot("22c_guia", wait: 1.5)
        tap("Siguiente")
        see("Página 2 de 3", 10)
        shot("22d_guia_ia")
        tap("Siguiente")
        see("Listo", 10)
        shot("22e_guia_clave")
        tap("Listo")
        gone("Página 3 de 3", 10)
        _ = reach("English", sideways: false)
        tap("English")
        see("Same as phone", 15)
        shot("22f_ingles")
        tap("Español")
        see("El del teléfono", 15)
        shot("22g_espanol")
        tap("Volver")
        see("Foto")
    }

    /// iOS pide permiso para la fototeca con un aviso del sistema. Si ya lo tenía, basta con que se vea [done].
    private func allowPhotos(unless done: String? = nil) {
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let button = system.alerts.buttons.element(boundBy: 1)
        for _ in 0..<5 {
            if let done, any(done).firstMatch.exists { return }
            if button.waitForExistence(timeout: 1) { return button.tap() }
        }
    }

    /// Aparece una versión nueva: aviso en la galería, detalle con sus novedades y el aviso diario.
    func testUpdate() {
        open("aviso")
        enter()
        see("Contraluz 99.0.0 está lista", 20)
        shot("23_aviso")
        tap("Contraluz 99.0.0 está lista")
        see("Contraluz 99.", 10, contains: true)
        shot("23b_novedades", wait: 2)
        tap("Avisarme de versiones nuevas")
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        if system.alerts.firstMatch.waitForExistence(timeout: 5) {
            shot("23c_permiso")
            system.alerts.buttons.element(boundBy: 1).tap()
        }
        shot("23d_aviso_activado", wait: 1.5)
        // Con el aviso activado la app tiene que volver a abrir.
        app.terminate()
        open("aviso")
        see("Foto", 30)
    }
}
