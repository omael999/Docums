package com.docufusion.core.convert

import com.docufusion.core.office.CellRange
import com.docufusion.core.office.Frac
import java.io.File

/** Tipo de documento que crea una plantilla. */
enum class TemplateKind { DOC, SHEET, DECK }

/** Una plantilla de la galería: [accent] es el color principal (hex) que también usa su vista previa. */
data class TemplateInfo(
    val id: String, val title: String, val subtitle: String, val kind: TemplateKind,
    val fileName: String, val accent: String, val category: String,
)

/**
 * Plantillas listas para rellenar: se crean como documentos normales de Escribe, Calcula o Presenta,
 * con textos de ejemplo entre corchetes para cambiarlos.
 */
object Templates {
    val all = listOf(
        TemplateInfo("cv", "Currículum", "Moderno, en una página", TemplateKind.DOC, "Currículum.docx", "0F6E5C", "Trabajo"),
        TemplateInfo("carta", "Carta formal", "Remitente, asunto y firma", TemplateKind.DOC, "Carta formal.docx", "2B579A", "Trabajo"),
        TemplateInfo("factura", "Factura", "IVA y totales que se calculan solos", TemplateKind.SHEET, "Factura.xlsx", "217346", "Trabajo"),
        TemplateInfo("acta", "Acta de reunión", "Asistentes, temas y acuerdos", TemplateKind.DOC, "Acta de reunión.docx", "5B4FB8", "Trabajo"),
        TemplateInfo("informe", "Informe", "Portada, índice y secciones", TemplateKind.DOC, "Informe.docx", "1F4E79", "Escuela"),
        TemplateInfo("proyecto", "Proyecto escolar", "Presentación para exponer en clase", TemplateKind.DECK, "Proyecto escolar.pptx", "7B4FB8", "Escuela"),
        TemplateInfo("presentacion", "Presentación", "Portada, agenda, datos y cierre", TemplateKind.DECK, "Presentación.pptx", "D35230", "Trabajo"),
        TemplateInfo("presupuesto", "Presupuesto mensual", "Ingresos, gastos y ahorro", TemplateKind.SHEET, "Presupuesto mensual.xlsx", "217346", "Personal"),
    )

    fun byId(id: String) = all.first { it.id == id }

    /** Crea el documento de la plantilla [id] en [out]. [deckTemplate]: .pptx en blanco (para presentaciones). */
    fun build(id: String, out: File, deckTemplate: File) {
        when (id) {
            "cv" -> out.outputStream().use { DocxWriter.write(cv(), it, A4_NARROW) }
            "carta" -> out.outputStream().use { DocxWriter.write(letter(), it, A4) }
            "acta" -> out.outputStream().use { DocxWriter.write(minutes(), it, A4) }
            "informe" -> out.outputStream().use { DocxWriter.write(report(), it, A4) }
            "factura" -> out.outputStream().use { XlsxWriter.write(listOf(invoice()), it) }
            "presupuesto" -> out.outputStream().use { XlsxWriter.write(listOf(budget()), it) }
            "presentacion" -> DeckBuilder.build(businessDeck(), deckTemplate, out)
            "proyecto" -> DeckBuilder.build(schoolDeck(), deckTemplate, out)
            else -> throw IllegalArgumentException("Plantilla desconocida: $id")
        }
    }

    // ------------------------------------------------------------------ ayudas

    private val A4 = PageSpec(11906, 16838, 1418, 1418, 1418, 1418)
    private val A4_NARROW = PageSpec(11906, 16838, 1134, 1134, 1134, 1134)
    private const val GRAY = "5D6B78"
    private const val LIGHT = "D9E2EA"

    private fun r(t: String, bold: Boolean = false, size: Float? = null, color: String? = null, italic: Boolean = false) =
        RRun(t, bold = bold, italic = italic, sizePt = size, color = color)

    private fun p(vararg runs: RRun, align: String? = null, before: Float? = null, after: Float? = null,
                  shade: String? = null, border: String? = null, list: Char? = null, heading: Int = 0) =
        RBlock.P(RPara(runs.toList(), align = align, spaceBeforePt = before, spaceAfterPt = after, shade = shade,
            borderBottom = border, list = list, heading = heading))

    private fun text(t: String, after: Float = 6f) = p(r(t, size = 11f), after = after)
    private fun bullet(t: String) = p(r(t, size = 11f), list = '•', after = 2f)
    private fun numbered(t: String) = p(r(t, size = 11f), list = '1', after = 2f)

    /** Título de sección: mayúsculas en el color de la plantilla, con una línea fina debajo. */
    private fun section(t: String, accent: String) =
        p(r(t.uppercase(), bold = true, size = 11f, color = accent), before = 14f, after = 6f, border = LIGHT)

    private fun cell(vararg lines: String, bold: Boolean = false) =
        lines.map { RPara(listOf(r(it, bold = bold, size = 10.5f))) }

    // ------------------------------------------------------------------ documentos

    private fun cv(): List<RBlock> {
        val a = "0F6E5C"
        return listOf(
            p(r("[Tu nombre y apellido]", bold = true, size = 28f, color = a), after = 0f),
            p(r("[Profesión o puesto que buscas]", size = 14f, color = GRAY), after = 6f),
            p(r("correo@ejemplo.com  ·  55 1234 5678  ·  Ciudad de México  ·  tuportafolio.com", size = 10f, color = GRAY), after = 10f, border = a),
            section("Perfil", a),
            text("[Dos o tres líneas sobre ti: qué haces mejor, qué te interesa y qué puedes aportar. Por ejemplo: diseñador con 3 años de experiencia en identidad visual y redes sociales, con buen ojo para el detalle y entregas a tiempo.]"),
            section("Experiencia", a),
            p(r("[Puesto]", bold = true, size = 11.5f), r("  ·  [Empresa]", size = 11.5f, color = a), after = 0f),
            p(r("[Mes y año de inicio] – [Mes y año de fin o «Actualidad»]  ·  [Ciudad]", size = 10f, color = GRAY, italic = true), after = 4f),
            bullet("[Logro concreto, con números si puedes: «Rediseñé el catálogo y las ventas en línea subieron 20 %».]"),
            bullet("[Responsabilidad principal.]"),
            bullet("[Herramientas o equipos con los que trabajaste.]"),
            p(r("[Puesto anterior]", bold = true, size = 11.5f), r("  ·  [Empresa]", size = 11.5f, color = a), before = 8f, after = 0f),
            p(r("[Fechas]  ·  [Ciudad]", size = 10f, color = GRAY, italic = true), after = 4f),
            bullet("[Logro o responsabilidad.]"),
            bullet("[Logro o responsabilidad.]"),
            section("Educación", a),
            p(r("[Carrera o certificado]", bold = true, size = 11.5f), r("  ·  [Escuela o universidad]", size = 11.5f, color = a), after = 0f),
            p(r("[Año de inicio] – [Año de fin]", size = 10f, color = GRAY, italic = true), after = 6f),
            section("Habilidades", a),
            text("[Habilidad]  ·  [Habilidad]  ·  [Habilidad]  ·  [Programa]  ·  [Programa]  ·  [Programa]"),
            section("Idiomas", a),
            text("Español (nativo)  ·  [Inglés (intermedio)]"),
        )
    }

    private fun letter(): List<RBlock> {
        val a = "2B579A"
        return listOf(
            p(r("[Tu nombre]", bold = true, size = 13f, color = a), align = "right", after = 0f),
            p(r("[Dirección]  ·  [Teléfono]  ·  [Correo]", size = 10f, color = GRAY), align = "right", after = 24f),
            p(r("[Ciudad], a [día] de [mes] de [año]", size = 11f), align = "right", after = 24f),
            p(r("[Nombre de quien recibe]", bold = true, size = 11f), after = 0f),
            p(r("[Cargo]", size = 11f), after = 0f),
            p(r("[Empresa o institución]", size = 11f), after = 18f),
            p(r("Asunto: ", bold = true, size = 11f), r("[Motivo de la carta en pocas palabras]", size = 11f), after = 18f),
            text("Estimado(a) [nombre]:", 12f),
            p(r("[Primer párrafo: preséntate y explica por qué escribes.]", size = 11f), align = "both", after = 10f),
            p(r("[Segundo párrafo: da los detalles necesarios, con fechas, datos o lo que solicitas.]", size = 11f), align = "both", after = 10f),
            p(r("[Tercer párrafo: cierra con lo que esperas que pase después y agradece su atención.]", size = 11f), align = "both", after = 24f),
            text("Atentamente,", 48f),
            p(r("______________________________", size = 11f, color = GRAY), after = 0f),
            p(r("[Tu nombre]", bold = true, size = 11f), after = 0f),
            p(r("[Tu cargo o firma]", size = 10f, color = GRAY)),
        )
    }

    private fun minutes(): List<RBlock> {
        val a = "5B4FB8"
        return listOf(
            p(r("Acta de reunión", bold = true, size = 24f, color = a), after = 2f),
            p(r("[Nombre del equipo o proyecto]", size = 13f, color = GRAY), after = 12f, border = a),
            RBlock.Table(listOf(
                listOf(cell("Fecha", bold = true), cell("[dd/mm/aaaa]"), cell("Hora", bold = true), cell("[hh:mm]")),
                listOf(cell("Lugar", bold = true), cell("[Sala o enlace]"), cell("Redacta", bold = true), cell("[Nombre]")),
            )),
            section("Asistentes", a),
            bullet("[Nombre] – [cargo]"), bullet("[Nombre] – [cargo]"), bullet("[Nombre] – [cargo]"),
            section("Orden del día", a),
            numbered("[Tema 1]"), numbered("[Tema 2]"), numbered("[Tema 3]"),
            section("Resumen de lo tratado", a),
            text("[Lo más importante que se habló de cada tema.]"),
            section("Acuerdos", a),
            RBlock.Table(listOf(
                listOf(cell("Acuerdo", bold = true), cell("Responsable", bold = true), cell("Fecha límite", bold = true)),
                listOf(cell("[Qué se va a hacer]"), cell("[Nombre]"), cell("[dd/mm/aaaa]")),
                listOf(cell("[Qué se va a hacer]"), cell("[Nombre]"), cell("[dd/mm/aaaa]")),
                listOf(cell("[Qué se va a hacer]"), cell("[Nombre]"), cell("[dd/mm/aaaa]")),
            ), listOf(4800, 2200, 2072)),
            section("Próxima reunión", a),
            text("[Fecha, hora y lugar]"),
        )
    }

    private fun report(): List<RBlock> {
        val a = "1F4E79"
        return listOf(
            p(r(" ", size = 11f), before = 150f),
            p(r("[TÍTULO DEL INFORME]", bold = true, size = 30f, color = a), after = 6f),
            p(r("[Subtítulo o tema]", size = 16f, color = GRAY), after = 40f, border = a),
            p(r("Materia: ", bold = true, size = 12f), r("[Nombre de la materia]", size = 12f), after = 2f),
            p(r("Presenta: ", bold = true, size = 12f), r("[Tu nombre]", size = 12f), after = 2f),
            p(r("Profesor(a): ", bold = true, size = 12f), r("[Nombre]", size = 12f), after = 2f),
            p(r("Fecha: ", bold = true, size = 12f), r("[dd/mm/aaaa]", size = 12f)),
            RBlock.PageBreak,
            p(r("Índice", bold = true, size = 18f, color = a), after = 10f),
            numbered("Introducción"), numbered("Desarrollo"), numbered("Resultados"), numbered("Conclusiones"), numbered("Referencias"),
            RBlock.PageBreak,
            p(r("1. Introducción"), heading = 1),
            p(r("[Presenta el tema, por qué es importante y qué vas a explicar en el informe.]", size = 11f), align = "both", after = 8f),
            p(r("2. Desarrollo"), heading = 1),
            p(r("2.1 [Primer punto]"), heading = 2),
            p(r("[Explica el primer punto con tus propias palabras y apóyate en las fuentes.]", size = 11f), align = "both", after = 8f),
            p(r("2.2 [Segundo punto]"), heading = 2),
            p(r("[Desarrolla el segundo punto.]", size = 11f), align = "both", after = 8f),
            p(r("3. Resultados"), heading = 1),
            RBlock.Table(listOf(
                listOf(cell("Concepto", bold = true), cell("Dato", bold = true), cell("Comentario", bold = true)),
                listOf(cell("[Concepto]"), cell("[Valor]"), cell("[Qué significa]")),
                listOf(cell("[Concepto]"), cell("[Valor]"), cell("[Qué significa]")),
            )),
            p(r("4. Conclusiones"), heading = 1),
            p(r("[Qué aprendiste y qué respuesta das a la pregunta del inicio.]", size = 11f), align = "both", after = 8f),
            p(r("5. Referencias"), heading = 1),
            p(r("[Apellido, Inicial. (Año). ", size = 11f), r("Título del libro o artículo", size = 11f, italic = true), r(". Editorial o sitio web.]", size = 11f)),
        )
    }

    // ------------------------------------------------------------------ hojas de cálculo

    private const val MONEY = "\"$\"#,##0.00"

    private fun invoice(): XSheet {
        val s = XSheet("Factura")
        val green = "217346"; val pale = "E8F3EC"
        s.colWidths.putAll(mapOf(0 to 11f, 1 to 42f, 2 to 16f, 3 to 16f))
        s[0, 0] = XCell("FACTURA", bold = true, color = "FFFFFF", fill = green)
        for (c in 1..3) s[c, 0] = XCell(null, fill = green)
        s.merges += CellRange(0, 0, 3, 0)
        s[0, 2] = XCell("[Tu empresa o nombre]", bold = true); s[2, 2] = XCell("Factura n.º", bold = true); s[3, 2] = XCell("[0001]")
        s[0, 3] = XCell("[RFC]"); s[2, 3] = XCell("Fecha", bold = true); s[3, 3] = XCell("[dd/mm/aaaa]")
        s[0, 4] = XCell("[Dirección · Teléfono · Correo]"); s[2, 4] = XCell("Vence", bold = true); s[3, 4] = XCell("[dd/mm/aaaa]")
        s[0, 6] = XCell("Cliente", bold = true, color = green)
        s[0, 7] = XCell("[Nombre o razón social del cliente]")
        s[0, 8] = XCell("[RFC · Dirección]")
        val head = 10
        for ((c, t) in listOf("Cantidad", "Descripción", "Precio unitario", "Importe").withIndex())
            s[c, head] = XCell(t, bold = true, color = "FFFFFF", fill = green)
        val first = head + 1; val last = head + 8
        val samples = listOf(Triple(2.0, "[Servicio o producto]", 850.0), Triple(1.0, "[Servicio o producto]", 1200.0))
        for (row in first..last) {
            val n = row + 1
            val sample = samples.getOrNull(row - first)
            val fill = if ((row - first) % 2 == 1) pale else null
            s[0, row] = XCell(sample?.first, fill = fill)
            s[1, row] = XCell(sample?.second, fill = fill)
            s[2, row] = XCell(sample?.third, fill = fill, numFmt = MONEY)
            s[3, row] = XCell(null, formula = "IF(A$n=\"\",\"\",A$n*C$n)", fill = fill, numFmt = MONEY)
        }
        val sub = last + 2
        s[2, sub] = XCell("Subtotal", bold = true); s[3, sub] = XCell(null, formula = "SUM(D${first + 1}:D${last + 1})", numFmt = MONEY)
        s[2, sub + 1] = XCell("IVA (16 %)", bold = true); s[3, sub + 1] = XCell(null, formula = "D${sub + 1}*0.16", numFmt = MONEY)
        s[2, sub + 2] = XCell("TOTAL", bold = true, color = "FFFFFF", fill = green)
        s[3, sub + 2] = XCell(null, formula = "D${sub + 1}+D${sub + 2}", bold = true, color = "FFFFFF", fill = green, numFmt = MONEY)
        s[0, sub + 4] = XCell("Forma de pago: [transferencia, efectivo…]  ·  Cuenta: [banco y CLABE]", italic = true)
        s[0, sub + 5] = XCell("Gracias por su preferencia.", italic = true, color = green)
        return s
    }

    private fun budget(): XSheet {
        val s = XSheet("Presupuesto")
        val green = "217346"; val red = "C62828"
        s.colWidths.putAll(mapOf(0 to 30f, 1 to 16f, 2 to 16f, 3 to 16f))
        s[0, 0] = XCell("PRESUPUESTO MENSUAL", bold = true, color = "FFFFFF", fill = green)
        for (c in 1..3) s[c, 0] = XCell(null, fill = green)
        s.merges += CellRange(0, 0, 3, 0)
        s[0, 1] = XCell("Mes: [mes y año]", italic = true)

        s[0, 3] = XCell("Ingresos", bold = true, color = green); s[1, 3] = XCell("Monto", bold = true, color = green)
        val inc = listOf("Sueldo" to 15000.0, "Trabajos extra" to 2500.0, "[Otro ingreso]" to null)
        for ((i, x) in inc.withIndex()) { s[0, 4 + i] = XCell(x.first); s[1, 4 + i] = XCell(x.second, numFmt = MONEY) }
        val incTotal = 4 + inc.size
        s[0, incTotal] = XCell("Total de ingresos", bold = true)
        s[1, incTotal] = XCell(null, formula = "SUM(B5:B${incTotal})", bold = true, numFmt = MONEY)

        val gh = incTotal + 2
        for ((c, t) in listOf("Gastos", "Planeado", "Real", "Diferencia").withIndex()) s[c, gh] = XCell(t, bold = true, color = red)
        val gastos = listOf("Renta o vivienda" to 5000.0, "Comida" to 3500.0, "Transporte" to 1200.0, "Servicios (luz, agua, internet)" to 900.0,
            "Teléfono" to 400.0, "Escuela o cursos" to 800.0, "Salidas y entretenimiento" to 1000.0, "[Otro gasto]" to null)
        for ((i, g) in gastos.withIndex()) {
            val row = gh + 1 + i; val n = row + 1
            s[0, row] = XCell(g.first); s[1, row] = XCell(g.second, numFmt = MONEY); s[2, row] = XCell(null, numFmt = MONEY)
            s[3, row] = XCell(null, formula = "IF(C$n=\"\",\"\",B$n-C$n)", numFmt = MONEY)
        }
        val gTotal = gh + 1 + gastos.size
        val f1 = gh + 2; val f2 = gTotal
        s[0, gTotal] = XCell("Total de gastos", bold = true)
        s[1, gTotal] = XCell(null, formula = "SUM(B$f1:B$f2)", bold = true, numFmt = MONEY)
        s[2, gTotal] = XCell(null, formula = "SUM(C$f1:C$f2)", bold = true, numFmt = MONEY)

        val sum = gTotal + 2
        s[0, sum] = XCell("Lo que te queda (ahorro)", bold = true, color = "FFFFFF", fill = green)
        s[1, sum] = XCell(null, formula = "B${incTotal + 1}-B${gTotal + 1}", bold = true, color = "FFFFFF", fill = green, numFmt = MONEY)
        s[0, sum + 1] = XCell("Porcentaje de ahorro", bold = true)
        s[1, sum + 1] = XCell(null, formula = "IF(B${incTotal + 1}=0,0,B${sum + 1}/B${incTotal + 1})", numFmt = "0%")
        s[0, sum + 3] = XCell("Escribe tus montos en las columnas «Planeado» y «Real»: los totales se calculan solos.", italic = true, color = GRAY)
        return s
    }

    // ------------------------------------------------------------------ presentaciones

    private const val W169 = 12192000L
    private const val H169 = 6858000L

    private fun tp(t: String, size: Float, color: String, bold: Boolean = false, align: String? = null, list: Char? = null) =
        RPara(listOf(RRun(t, bold = bold, sizePt = size, color = color)), align = align, list = list)

    private fun box(x: Float, y: Float, w: Float, h: Float, paras: List<RPara>, fill: String? = null) =
        ImportedShape.Text(Frac(x, y, w, h), paras, fill)

    /** Diapositiva de título con una franja de color a la izquierda. */
    private fun titled(title: String, accent: String, vararg extra: ImportedShape) = ImportedSlide(
        listOf(box(0f, 0f, 0.012f, 1f, listOf(RPara(emptyList())), accent),
            box(0.06f, 0.06f, 0.88f, 0.16f, listOf(tp(title, 32f, "1E2A38", bold = true)))) + extra,
        background = "FFFFFF")

    private fun businessDeck(): ImportedDeck {
        val a = "D35230"; val dark = "1E2A38"
        val cover = ImportedSlide(listOf(
            box(0.07f, 0.30f, 0.86f, 0.2f, listOf(tp("[Título de la presentación]", 44f, "FFFFFF", bold = true))),
            box(0.07f, 0.50f, 0.86f, 0.1f, listOf(tp("[Subtítulo: de qué trata en una frase]", 20f, "F2C4B5"))),
            box(0.07f, 0.66f, 0.12f, 0.008f, listOf(RPara(emptyList())), a),
            box(0.07f, 0.72f, 0.86f, 0.08f, listOf(tp("[Tu nombre]  ·  [Empresa]  ·  [Fecha]", 14f, "C9D1DA"))),
        ), background = dark)
        val agenda = titled("Agenda", a, box(0.08f, 0.28f, 0.84f, 0.62f, listOf(
            tp("[Contexto]", 22f, dark, list = '1'), tp("[El problema o la oportunidad]", 22f, dark, list = '1'),
            tp("[Nuestra propuesta]", 22f, dark, list = '1'), tp("[Resultados esperados]", 22f, dark, list = '1'),
            tp("[Siguientes pasos]", 22f, dark, list = '1'))))
        val two = titled("[Idea principal]", a,
            box(0.06f, 0.28f, 0.42f, 0.6f, listOf(tp("[Punto A]", 20f, a, bold = true),
                tp("[Explica la primera idea en dos o tres líneas.]", 16f, dark)), "FBEDE8"),
            box(0.52f, 0.28f, 0.42f, 0.6f, listOf(tp("[Punto B]", 20f, a, bold = true),
                tp("[Explica la segunda idea en dos o tres líneas.]", 16f, dark)), "FBEDE8"))
        fun stat(x: Float, n: String, l: String) = box(x, 0.32f, 0.27f, 0.42f,
            listOf(tp(n, 44f, a, bold = true, align = "center"), tp(l, 16f, dark, align = "center")), "F4F6F8")
        val numbers = titled("En números", a, stat(0.06f, "[85 %]", "[de clientes satisfechos]"),
            stat(0.365f, "[3×]", "[más rápido que antes]"), stat(0.67f, "[1,200]", "[usuarios nuevos]"))
        val end = ImportedSlide(listOf(
            box(0.07f, 0.34f, 0.86f, 0.2f, listOf(tp("¡Gracias!", 54f, "FFFFFF", bold = true, align = "center"))),
            box(0.07f, 0.56f, 0.86f, 0.1f, listOf(tp("[correo@ejemplo.com]  ·  [teléfono]", 18f, "F2C4B5", align = "center"))),
        ), background = dark)
        return ImportedDeck(W169, H169, listOf(cover, agenda, two, numbers, end))
    }

    private fun schoolDeck(): ImportedDeck {
        val a = "7B4FB8"; val dark = "2A1F3D"
        val cover = ImportedSlide(listOf(
            box(0.07f, 0.22f, 0.86f, 0.1f, listOf(tp("[Nombre de la materia]", 18f, "D9CCF0"))),
            box(0.07f, 0.32f, 0.86f, 0.22f, listOf(tp("[Título del proyecto]", 44f, "FFFFFF", bold = true))),
            box(0.07f, 0.60f, 0.86f, 0.2f, listOf(tp("Equipo: [Nombre], [Nombre], [Nombre]", 16f, "FFFFFF"),
                tp("Profesor(a): [Nombre]  ·  [Fecha]", 16f, "D9CCF0"))),
        ), background = dark)
        fun bullets(title: String, vararg items: String) = titled(title, a,
            box(0.08f, 0.28f, 0.84f, 0.62f, items.map { tp(it, 22f, "2A2A2A", list = '•') }))
        return ImportedDeck(W169, H169, listOf(
            cover,
            bullets("Introducción", "[¿De qué trata el proyecto?]", "[¿Por qué elegimos este tema?]"),
            bullets("Objetivos", "[Objetivo general]", "[Objetivo específico 1]", "[Objetivo específico 2]"),
            bullets("Desarrollo", "[Paso o tema 1]", "[Paso o tema 2]", "[Paso o tema 3]"),
            bullets("Resultados", "[Qué obtuvimos]", "[Dato o gráfica importante]"),
            bullets("Conclusiones", "[Qué aprendimos]", "[Qué haríamos diferente]"),
            bullets("Referencias", "[Autor (año). Título. Fuente.]", "[Autor (año). Título. Fuente.]"),
        ))
    }
}
