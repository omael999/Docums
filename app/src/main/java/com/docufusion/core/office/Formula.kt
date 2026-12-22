package com.docufusion.core.office

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** Valor de una celda o de una expresión. */
sealed class FValue {
    data class Num(val v: Double) : FValue()
    data class Str(val v: String) : FValue()
    data class Bool(val v: Boolean) : FValue()
    data class Err(val code: String) : FValue()           // #DIV/0!, #VALUE!, #REF!, #NAME?, #N/A
    object Empty : FValue()
    class Range(val cells: List<List<FValue>>) : FValue() { val flat by lazy(LazyThreadSafetyMode.NONE) { cells.flatten() } }
}

/** Catálogo de funciones (nombre en español para la interfaz, nombre real en el archivo). */
object FormulaCatalog {
    data class Fn(val es: String, val en: String, val syntax: String, val help: String)

    val functions = listOf(
        Fn("SUMA", "SUM", "SUMA(A1:A10)", "Suma un rango de celdas"),
        Fn("PROMEDIO", "AVERAGE", "PROMEDIO(A1:A10)", "Media aritmética"),
        Fn("CONTAR", "COUNT", "CONTAR(A1:A10)", "Cuenta las celdas con números"),
        Fn("CONTARA", "COUNTA", "CONTARA(A1:A10)", "Cuenta las celdas que no están vacías"),
        Fn("MAX", "MAX", "MAX(A1:A10)", "Valor máximo"),
        Fn("MIN", "MIN", "MIN(A1:A10)", "Valor mínimo"),
        Fn("SI", "IF", "SI(A1>10; \"Sí\"; \"No\")", "Devuelve un valor u otro según una condición"),
        Fn("SUMAR.SI", "SUMIF", "SUMAR.SI(A1:A10; \">5\")", "Suma las celdas que cumplen un criterio"),
        Fn("CONTAR.SI", "COUNTIF", "CONTAR.SI(A1:A10; \"Café\")", "Cuenta las celdas que cumplen un criterio"),
        Fn("PROMEDIO.SI", "AVERAGEIF", "PROMEDIO.SI(A1:A10; \">0\")", "Media de las celdas que cumplen un criterio"),
        Fn("BUSCARV", "VLOOKUP", "BUSCARV(\"Té\"; A1:C10; 2; FALSO)", "Busca en la primera columna y devuelve otra"),
        Fn("SI.ERROR", "IFERROR", "SI.ERROR(A1/B1; 0)", "Valor alternativo si hay error"),
        Fn("Y", "AND", "Y(A1>0; B1>0)", "Verdadero si todas las condiciones lo son"),
        Fn("O", "OR", "O(A1>0; B1>0)", "Verdadero si alguna condición lo es"),
        Fn("NO", "NOT", "NO(A1>0)", "Invierte una condición"),
        Fn("REDONDEAR", "ROUND", "REDONDEAR(A1; 2)", "Redondea a N decimales"),
        Fn("ENTERO", "INT", "ENTERO(A1)", "Parte entera"),
        Fn("ABS", "ABS", "ABS(A1)", "Valor absoluto"),
        Fn("RAIZ", "SQRT", "RAIZ(A1)", "Raíz cuadrada"),
        Fn("POTENCIA", "POWER", "POTENCIA(A1; 2)", "Eleva a una potencia"),
        Fn("RESIDUO", "MOD", "RESIDUO(A1; 2)", "Resto de una división"),
        Fn("PRODUCTO", "PRODUCT", "PRODUCTO(A1:A5)", "Multiplica los valores"),
        Fn("CONCATENAR", "CONCATENATE", "CONCATENAR(A1; \" \"; B1)", "Une textos"),
        Fn("MAYUSC", "UPPER", "MAYUSC(A1)", "Texto en mayúsculas"),
        Fn("MINUSC", "LOWER", "MINUSC(A1)", "Texto en minúsculas"),
        Fn("LARGO", "LEN", "LARGO(A1)", "Número de caracteres"),
        Fn("IZQUIERDA", "LEFT", "IZQUIERDA(A1; 3)", "Primeros caracteres"),
        Fn("DERECHA", "RIGHT", "DERECHA(A1; 3)", "Últimos caracteres"),
        Fn("EXTRAE", "MID", "EXTRAE(A1; 2; 3)", "Caracteres desde una posición"),
        Fn("ESPACIOS", "TRIM", "ESPACIOS(A1)", "Quita espacios sobrantes"),
        Fn("HOY", "TODAY", "HOY()", "Fecha de hoy"),
        Fn("AHORA", "NOW", "AHORA()", "Fecha y hora actuales"),
        Fn("PI", "PI", "PI()", "El número π"),
        // Búsqueda y referencia
        Fn("BUSCARX", "XLOOKUP", "BUSCARX(\"Té\"; A1:A10; C1:C10; \"No está\")", "Busca un valor y devuelve el de la misma fila de otro rango"),
        Fn("BUSCARH", "HLOOKUP", "BUSCARH(\"Ene\"; A1:F3; 2; FALSO)", "Busca en la primera fila y devuelve otra"),
        Fn("INDICE", "INDEX", "INDICE(A1:C10; 2; 3)", "Valor en una fila y columna de un rango"),
        Fn("COINCIDIR", "MATCH", "COINCIDIR(\"Té\"; A1:A10; 0)", "Posición de un valor en un rango"),
        Fn("BUSCAR", "LOOKUP", "BUSCAR(5; A1:A10; B1:B10)", "Busca un valor en un rango ordenado"),
        Fn("ELEGIR", "CHOOSE", "ELEGIR(2; \"a\"; \"b\"; \"c\")", "Elige un valor de una lista por su número"),
        Fn("FILAS", "ROWS", "FILAS(A1:A10)", "Número de filas de un rango"),
        Fn("COLUMNAS", "COLUMNS", "COLUMNAS(A1:C1)", "Número de columnas de un rango"),
        // Lógicas
        Fn("SI.CONJUNTO", "IFS", "SI.CONJUNTO(A1>90; \"A\"; A1>70; \"B\"; VERDADERO; \"C\")", "Varias condiciones en orden"),
        Fn("CAMBIAR", "SWITCH", "CAMBIAR(A1; 1; \"Uno\"; 2; \"Dos\"; \"Otro\")", "Compara un valor con una lista"),
        Fn("SI.ND", "IFNA", "SI.ND(BUSCARV(...); \"No está\")", "Valor alternativo si es #N/A"),
        Fn("XO", "XOR", "XO(A1>0; B1>0)", "Verdadero si un número impar de condiciones lo son"),
        Fn("VERDADERO", "TRUE", "VERDADERO()", "El valor lógico VERDADERO"),
        Fn("FALSO", "FALSE", "FALSO()", "El valor lógico FALSO"),
        // Matemáticas
        Fn("SUMAR.SI.CONJUNTO", "SUMIFS", "SUMAR.SI.CONJUNTO(C1:C10; A1:A10; \"Norte\"; B1:B10; \">5\")", "Suma con varios criterios"),
        Fn("CONTAR.SI.CONJUNTO", "COUNTIFS", "CONTAR.SI.CONJUNTO(A1:A10; \"Norte\"; B1:B10; \">5\")", "Cuenta con varios criterios"),
        Fn("PROMEDIO.SI.CONJUNTO", "AVERAGEIFS", "PROMEDIO.SI.CONJUNTO(C1:C10; A1:A10; \"Norte\")", "Media con varios criterios"),
        Fn("MAX.SI.CONJUNTO", "MAXIFS", "MAX.SI.CONJUNTO(C1:C10; A1:A10; \"Norte\")", "Máximo con criterios"),
        Fn("MIN.SI.CONJUNTO", "MINIFS", "MIN.SI.CONJUNTO(C1:C10; A1:A10; \"Norte\")", "Mínimo con criterios"),
        Fn("SUMAPRODUCTO", "SUMPRODUCT", "SUMAPRODUCTO(A1:A5; B1:B5)", "Suma de los productos de dos rangos"),
        Fn("SUBTOTALES", "SUBTOTAL", "SUBTOTALES(9; A1:A10)", "Subtotal (1 promedio, 2 contar, 9 suma…)"),
        Fn("REDONDEAR.MAS", "ROUNDUP", "REDONDEAR.MAS(A1; 0)", "Redondea hacia arriba"),
        Fn("REDONDEAR.MENOS", "ROUNDDOWN", "REDONDEAR.MENOS(A1; 0)", "Redondea hacia abajo"),
        Fn("REDOND.MULT", "MROUND", "REDOND.MULT(A1; 5)", "Redondea al múltiplo más cercano"),
        Fn("MULTIPLO.SUPERIOR", "CEILING", "MULTIPLO.SUPERIOR(A1; 5)", "Redondea hacia arriba a un múltiplo"),
        Fn("MULTIPLO.INFERIOR", "FLOOR", "MULTIPLO.INFERIOR(A1; 5)", "Redondea hacia abajo a un múltiplo"),
        Fn("TRUNCAR", "TRUNC", "TRUNCAR(A1; 2)", "Quita decimales sin redondear"),
        Fn("COCIENTE", "QUOTIENT", "COCIENTE(A1; B1)", "Parte entera de una división"),
        Fn("SIGNO", "SIGN", "SIGNO(A1)", "1, 0 o -1 según el signo"),
        Fn("EXP", "EXP", "EXP(1)", "e elevado a un número"),
        Fn("LN", "LN", "LN(A1)", "Logaritmo natural"),
        Fn("LOG", "LOG", "LOG(A1; 2)", "Logaritmo en una base (10 si no se indica)"),
        Fn("LOG10", "LOG10", "LOG10(A1)", "Logaritmo en base 10"),
        Fn("FACT", "FACT", "FACT(5)", "Factorial"),
        Fn("COMBINAT", "COMBIN", "COMBINAT(10; 3)", "Combinaciones sin repetición"),
        Fn("M.C.D", "GCD", "M.C.D(12; 18)", "Máximo común divisor"),
        Fn("M.C.M", "LCM", "M.C.M(4; 6)", "Mínimo común múltiplo"),
        Fn("ALEATORIO", "RAND", "ALEATORIO()", "Número aleatorio entre 0 y 1"),
        Fn("ALEATORIO.ENTRE", "RANDBETWEEN", "ALEATORIO.ENTRE(1; 100)", "Entero aleatorio entre dos números"),
        Fn("SUMA.CUADRADOS", "SUMSQ", "SUMA.CUADRADOS(A1:A5)", "Suma de los cuadrados"),
        Fn("SENO", "SIN", "SENO(RADIANES(30))", "Seno de un ángulo en radianes"),
        Fn("COS", "COS", "COS(A1)", "Coseno"),
        Fn("TAN", "TAN", "TAN(A1)", "Tangente"),
        Fn("RADIANES", "RADIANS", "RADIANES(180)", "Grados a radianes"),
        Fn("GRADOS", "DEGREES", "GRADOS(PI())", "Radianes a grados"),
        Fn("NUMERO.ROMANO", "ROMAN", "NUMERO.ROMANO(2026)", "Número en números romanos"),
        // Estadísticas
        Fn("MEDIANA", "MEDIAN", "MEDIANA(A1:A10)", "Valor central"),
        Fn("MODA.UNO", "MODE.SNGL", "MODA.UNO(A1:A10)", "Valor más repetido"),
        Fn("MODA", "MODE", "MODA(A1:A10)", "Valor más repetido"),
        Fn("DESVEST.M", "STDEV.S", "DESVEST.M(A1:A10)", "Desviación estándar de una muestra"),
        Fn("DESVEST.P", "STDEV.P", "DESVEST.P(A1:A10)", "Desviación estándar de la población"),
        Fn("DESVEST", "STDEV", "DESVEST(A1:A10)", "Desviación estándar de una muestra"),
        Fn("VAR.S", "VAR.S", "VAR.S(A1:A10)", "Varianza de una muestra"),
        Fn("VAR.P", "VAR.P", "VAR.P(A1:A10)", "Varianza de la población"),
        Fn("VAR", "VAR", "VAR(A1:A10)", "Varianza de una muestra"),
        Fn("K.ESIMO.MAYOR", "LARGE", "K.ESIMO.MAYOR(A1:A10; 2)", "El k-ésimo valor más grande"),
        Fn("K.ESIMO.MENOR", "SMALL", "K.ESIMO.MENOR(A1:A10; 2)", "El k-ésimo valor más pequeño"),
        Fn("JERARQUIA.EQV", "RANK.EQ", "JERARQUIA.EQV(A1; A$1:A$10)", "Puesto de un número en una lista"),
        Fn("JERARQUIA", "RANK", "JERARQUIA(A1; A$1:A$10)", "Puesto de un número en una lista"),
        Fn("CONTAR.BLANCO", "COUNTBLANK", "CONTAR.BLANCO(A1:A10)", "Cuenta las celdas vacías"),
        Fn("PERCENTIL.INC", "PERCENTILE.INC", "PERCENTIL.INC(A1:A10; 0,9)", "Percentil"),
        Fn("PERCENTIL", "PERCENTILE", "PERCENTIL(A1:A10; 0,9)", "Percentil"),
        Fn("CUARTIL.INC", "QUARTILE.INC", "CUARTIL.INC(A1:A10; 1)", "Cuartil"),
        Fn("CUARTIL", "QUARTILE", "CUARTIL(A1:A10; 1)", "Cuartil"),
        Fn("COEF.DE.CORREL", "CORREL", "COEF.DE.CORREL(A1:A10; B1:B10)", "Correlación entre dos rangos"),
        Fn("PENDIENTE", "SLOPE", "PENDIENTE(B1:B10; A1:A10)", "Pendiente de la recta de regresión"),
        Fn("INTERSECCION.EJE", "INTERCEPT", "INTERSECCION.EJE(B1:B10; A1:A10)", "Ordenada al origen de la recta"),
        Fn("PRONOSTICO.LINEAL", "FORECAST.LINEAR", "PRONOSTICO.LINEAL(11; B1:B10; A1:A10)", "Previsión con una recta"),
        Fn("PRONOSTICO", "FORECAST", "PRONOSTICO(11; B1:B10; A1:A10)", "Previsión con una recta"),
        Fn("PROMEDIOA", "AVERAGEA", "PROMEDIOA(A1:A10)", "Media contando textos como 0"),
        // Texto
        Fn("UNIRCADENAS", "TEXTJOIN", "UNIRCADENAS(\", \"; VERDADERO; A1:A5)", "Une textos con un separador"),
        Fn("CONCAT", "CONCAT", "CONCAT(A1:C1)", "Une textos de rangos"),
        Fn("NOMPROPIO", "PROPER", "NOMPROPIO(A1)", "Primera letra de cada palabra en mayúscula"),
        Fn("SUSTITUIR", "SUBSTITUTE", "SUSTITUIR(A1; \"a\"; \"b\")", "Cambia un texto por otro"),
        Fn("REEMPLAZAR", "REPLACE", "REEMPLAZAR(A1; 1; 3; \"xyz\")", "Cambia caracteres por posición"),
        Fn("ENCONTRAR", "FIND", "ENCONTRAR(\"a\"; A1)", "Posición de un texto (distingue mayúsculas)"),
        Fn("HALLAR", "SEARCH", "HALLAR(\"a\"; A1)", "Posición de un texto"),
        Fn("REPETIR", "REPT", "REPETIR(\"*\"; 5)", "Repite un texto"),
        Fn("TEXTO", "TEXT", "TEXTO(A1; \"dd/mm/aaaa\")", "Número o fecha con un formato"),
        Fn("VALOR", "VALUE", "VALOR(\"12,5\")", "Convierte un texto en número"),
        Fn("IGUAL", "EXACT", "IGUAL(A1; B1)", "Compara dos textos exactamente"),
        Fn("CARACTER", "CHAR", "CARACTER(65)", "Carácter de un código"),
        Fn("CODIGO", "CODE", "CODIGO(\"A\")", "Código del primer carácter"),
        Fn("LIMPIAR", "CLEAN", "LIMPIAR(A1)", "Quita caracteres no imprimibles"),
        Fn("DECIMAL", "FIXED", "DECIMAL(A1; 2)", "Número como texto con decimales"),
        Fn("TEXTOANTES", "TEXTBEFORE", "TEXTOANTES(A1; \"@\")", "Texto antes de un separador"),
        Fn("TEXTODESPUES", "TEXTAFTER", "TEXTODESPUES(A1; \"@\")", "Texto después de un separador"),
        // Fecha y hora
        Fn("FECHA", "DATE", "FECHA(2026; 12; 31)", "Fecha a partir de año, mes y día"),
        Fn("AÑO", "YEAR", "AÑO(A1)", "Año de una fecha"),
        Fn("MES", "MONTH", "MES(A1)", "Mes de una fecha"),
        Fn("DIA", "DAY", "DIA(A1)", "Día de una fecha"),
        Fn("HORA", "HOUR", "HORA(A1)", "Hora"),
        Fn("MINUTO", "MINUTE", "MINUTO(A1)", "Minutos"),
        Fn("SEGUNDO", "SECOND", "SEGUNDO(A1)", "Segundos"),
        Fn("NSHORA", "TIME", "NSHORA(14; 30; 0)", "Hora a partir de horas, minutos y segundos"),
        Fn("DIASEM", "WEEKDAY", "DIASEM(A1; 2)", "Día de la semana (1 a 7)"),
        Fn("NUM.DE.SEMANA", "WEEKNUM", "NUM.DE.SEMANA(A1; 2)", "Número de semana del año"),
        Fn("FECHA.MES", "EDATE", "FECHA.MES(A1; 3)", "Fecha N meses después"),
        Fn("FIN.MES", "EOMONTH", "FIN.MES(A1; 0)", "Último día del mes"),
        Fn("SIFECHA", "DATEDIF", "SIFECHA(A1; B1; \"Y\")", "Diferencia entre fechas en años, meses o días"),
        Fn("DIAS", "DAYS", "DIAS(B1; A1)", "Días entre dos fechas"),
        Fn("DIAS.LAB", "NETWORKDAYS", "DIAS.LAB(A1; B1)", "Días laborables entre dos fechas"),
        Fn("DIA.LAB", "WORKDAY", "DIA.LAB(A1; 10)", "Fecha tras N días laborables"),
        Fn("FECHANUMERO", "DATEVALUE", "FECHANUMERO(\"31/12/2026\")", "Convierte un texto en fecha"),
        // Información
        Fn("ESBLANCO", "ISBLANK", "ESBLANCO(A1)", "¿La celda está vacía?"),
        Fn("ESNUMERO", "ISNUMBER", "ESNUMERO(A1)", "¿Es un número?"),
        Fn("ESTEXTO", "ISTEXT", "ESTEXTO(A1)", "¿Es un texto?"),
        Fn("ESERROR", "ISERROR", "ESERROR(A1)", "¿Es un error?"),
        Fn("ESNOD", "ISNA", "ESNOD(A1)", "¿Es #N/A?"),
        Fn("ESLOGICO", "ISLOGICAL", "ESLOGICO(A1)", "¿Es VERDADERO o FALSO?"),
        Fn("ES.PAR", "ISEVEN", "ES.PAR(A1)", "¿Es par?"),
        Fn("ES.IMPAR", "ISODD", "ES.IMPAR(A1)", "¿Es impar?"),
        Fn("NOD", "NA", "NOD()", "El error #N/A"),
        // Finanzas
        Fn("PAGO", "PMT", "PAGO(5%/12; 60; -10000)", "Cuota de un préstamo"),
        Fn("PAGOINT", "IPMT", "PAGOINT(5%/12; 1; 60; -10000)", "Intereses de una cuota"),
        Fn("PAGOPRIN", "PPMT", "PAGOPRIN(5%/12; 1; 60; -10000)", "Capital de una cuota"),
        Fn("VA", "PV", "VA(5%/12; 60; -200)", "Valor actual"),
        Fn("VF", "FV", "VF(5%/12; 60; -200)", "Valor futuro"),
        Fn("NPER", "NPER", "NPER(5%/12; -200; 10000)", "Número de pagos"),
        Fn("TASA", "RATE", "TASA(60; -200; 10000)", "Interés por periodo"),
        Fn("VNA", "NPV", "VNA(10%; B1:B5)", "Valor neto actual"),
        Fn("TIR", "IRR", "TIR(B1:B6)", "Tasa interna de retorno"),
        Fn("SLN", "SLN", "SLN(10000; 1000; 5)", "Amortización lineal"),
    )
    /** Funciones nuevas de Excel: en el archivo se escriben con "_xlfn." delante. */
    val NEW_IN_FILE = setOf("XLOOKUP", "IFS", "SWITCH", "IFNA", "XOR", "MAXIFS", "MINIFS", "TEXTJOIN", "CONCAT", "MODE.SNGL", "STDEV.S",
        "STDEV.P", "VAR.S", "VAR.P", "RANK.EQ", "PERCENTILE.INC", "QUARTILE.INC", "FORECAST.LINEAR", "DAYS", "TEXTBEFORE", "TEXTAFTER")
    private val esToEn = functions.associate { it.es to it.en }
    private val enToEs = functions.associate { it.en to it.es }

    /**
     * Convierte lo que escribe el usuario ("=SUMA(A1:A3; 2,5)") al formato del archivo ("SUM(A1:A3,2.5)").
     * Acepta también la notación inglesa directamente.
     */
    fun toFile(userFormula: String): String {
        val f = userFormula.trim().removePrefix("=")
        // En España "2,5" es un número y los argumentos van con ';'; en México la coma separa argumentos
        val commaDecimal = OfficeLocale.decimal == ','
        val spanish = f.contains(';') && commaDecimal
        val sb = StringBuilder()
        var i = 0
        while (i < f.length) {
            val ch = f[i]
            when {
                ch == '"' -> { val end = f.indexOf('"', i + 1).let { if (it < 0) f.length - 1 else it }; sb.append(f, i, end + 1); i = end + 1 }
                // 'Mi hoja'!A1: el nombre de la hoja, tal cual
                ch == '\'' -> { val end = f.indexOf("'!", i + 1).let { if (it < 0) f.length - 1 else it }; sb.append(f, i, end + 1); i = end + 1 }
                ch.isLetter() || ch == '_' -> {
                    var j = i
                    while (j < f.length && (f[j].isLetterOrDigit() || f[j] == '.' || f[j] == '_' || f[j] == '$')) j++
                    val word = f.substring(i, j)
                    val up = word.uppercase()
                    val isFn = j < f.length && f[j] == '('
                    val isSheet = j < f.length && f[j] == '!'
                    sb.append(when {
                        isSheet -> word                       // nombre de hoja: tal cual
                        isFn -> (esToEn[up] ?: up).let { if (it in NEW_IN_FILE) "_xlfn.$it" else it }
                        up == "VERDADERO" -> "TRUE"
                        up == "FALSO" -> "FALSE"
                        else -> word.uppercase()
                    })
                    i = j
                }
                ch == ';' -> { sb.append(','); i++; while (i < f.length && f[i] == ' ') i++ }
                !spanish && ch == ',' && !(commaDecimal && i > 0 && f[i - 1].isDigit() && i + 1 < f.length && f[i + 1].isDigit()) -> { sb.append(','); i++; while (i < f.length && f[i] == ' ') i++ }
                spanish && ch == ',' && i > 0 && f[i - 1].isDigit() && i + 1 < f.length && f[i + 1].isDigit() -> { sb.append('.'); i++ }
                else -> { sb.append(ch); i++ }
            }
        }
        return sb.toString()
    }

    /** Formato del archivo -> lo que ve el usuario (funciones en español, ";" como separador). */
    fun toUser(fileFormula: String): String {
        val f = fileFormula
        val sb = StringBuilder("=")
        var i = 0
        while (i < f.length) {
            val ch = f[i]
            when {
                ch == '"' -> { val end = f.indexOf('"', i + 1).let { if (it < 0) f.length - 1 else it }; sb.append(f, i, end + 1); i = end + 1 }
                // 'Mi hoja'!A1: el nombre de la hoja, tal cual
                ch == '\'' -> { val end = f.indexOf("'!", i + 1).let { if (it < 0) f.length - 1 else it }; sb.append(f, i, end + 1); i = end + 1 }
                ch.isLetter() || ch == '_' -> {
                    var j = i
                    while (j < f.length && (f[j].isLetterOrDigit() || f[j] == '.' || f[j] == '_' || f[j] == '$')) j++
                    val word = f.substring(i, j)
                    val isFn = j < f.length && f[j] == '('
                    sb.append(when {
                        isFn -> enToEs[word.uppercase().removePrefix("_XLFN.")] ?: word
                        word == "TRUE" -> "VERDADERO"
                        word == "FALSE" -> "FALSO"
                        else -> word
                    })
                    i = j
                }
                ch == ',' -> { sb.append(OfficeLocale.listSeparator).append(' '); i++ }
                ch == '.' && i > 0 && f[i - 1].isDigit() && i + 1 < f.length && f[i + 1].isDigit() -> { sb.append(OfficeLocale.decimal); i++ }
                else -> { sb.append(ch); i++ }
            }
        }
        return sb.toString()
    }
}

/**
 * Evaluador de fórmulas de Excel (subconjunto habitual): aritmética, comparaciones, "&",
 * porcentajes, referencias A1/$A$1, rangos, otras hojas ('Hoja 2'!A1) y las funciones del catálogo.
 */
class FormulaEvaluator(
    private val cellValue: (sheet: String?, col: Int, row: Int) -> FValue,
    private val date1904: Boolean = false,
    /** Fórmula o referencia de un nombre definido (null = no existe). */
    private val names: (String) -> String? = { null },
    /** Columnas y filas usadas de una hoja, para A:A. */
    private val size: (sheet: String?) -> Pair<Int, Int> = { 26 to 1000 },
    private val depth: Int = 0,
    /** Celdas que SUBTOTALES no cuenta: otros subtotales y filas ocultas por el filtro. */
    private val subtotalSkips: (sheet: String?, col: Int, row: Int) -> Boolean = { _, _, _ -> false },
    private val rangeCache: (sheet: String?, c1: Int, r1: Int, c2: Int, r2: Int, make: () -> FValue.Range) -> FValue.Range = { _, _, _, _, _, make -> make() },
) {
    fun evaluate(formula: String): FValue = try {
        val p = Parser(formula.removePrefix("="))
        val v = p.expr()
        if (!p.atEnd()) FValue.Err("#NAME?") else v
    } catch (e: FormulaError) { FValue.Err(e.code) } catch (e: Exception) { FValue.Err("#VALUE!") }

    private class FormulaError(val code: String) : RuntimeException()

    private inner class Parser(private val s: String) {
        private var i = 0
        private var inSubtotal = 0
        fun atEnd(): Boolean { ws(); return i >= s.length }
        private fun ws() { while (i < s.length && s[i] == ' ') i++ }
        private fun peek(str: String): Boolean { ws(); return s.startsWith(str, i) }
        private fun eat(str: String): Boolean { if (peek(str)) { i += str.length; return true }; return false }

        fun expr(): FValue = comparison()

        private fun comparison(): FValue {
            var l = concat()
            while (true) {
                val op = listOf("<=", ">=", "<>", "=", "<", ">").firstOrNull { peek(it) } ?: return l
                i += op.length
                val r = concat()
                l = FValue.Bool(compare(l, r, op))
            }
        }

        private fun concat(): FValue {
            var l = additive()
            while (eat("&")) { val r = additive(); l = FValue.Str(text(l) + text(r)) }
            return l
        }

        private fun additive(): FValue {
            var l = term()
            while (true) {
                l = when {
                    eat("+") -> num2(l, term()) { a, b -> a + b }
                    peek("-") -> { i++; num2(l, term()) { a, b -> a - b } }
                    else -> return l
                }
            }
        }

        private fun term(): FValue {
            var l = power()
            while (true) {
                l = when {
                    eat("*") -> num2(l, power()) { a, b -> a * b }
                    eat("/") -> { val r = power(); if (num(r) == 0.0) FValue.Err("#DIV/0!") else num2(l, r) { a, b -> a / b } }
                    else -> return l
                }
            }
        }

        private fun power(): FValue {
            var l = unary()
            while (eat("^")) { val r = unary(); l = num2(l, r) { a, b -> a.pow(b) } }
            return l
        }

        private fun unary(): FValue = when {
            eat("-") -> num1(unary()) { -it }
            eat("+") -> unary()
            else -> { val v = primary(); if (eat("%")) num1(v) { it / 100 } else v }
        }

        private fun primary(): FValue {
            ws()
            if (i >= s.length) throw FormulaError("#VALUE!")
            val ch = s[i]
            if (ch == '(') { i++; val v = expr(); if (!eat(")")) throw FormulaError("#VALUE!"); return v }
            if (ch == '"') {
                val sb = StringBuilder(); i++
                while (i < s.length) {
                    if (s[i] == '"') { if (i + 1 < s.length && s[i + 1] == '"') { sb.append('"'); i += 2; continue }; i++; break }
                    sb.append(s[i]); i++
                }
                return FValue.Str(sb.toString())
            }
            if (ch.isDigit() || ch == '.') {
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (i < s.length && (s[i] == 'E' || s[i] == 'e')) { i++; if (i < s.length && (s[i] == '+' || s[i] == '-')) i++; while (i < s.length && s[i].isDigit()) i++ }
                return FValue.Num(s.substring(start, i).toDouble())
            }
            // Referencia a otra hoja: 'Mi hoja'!A1 o Hoja2!A1
            var sheet: String? = null
            if (ch == '\'') {
                val end = s.indexOf("'!", i + 1)
                if (end < 0) throw FormulaError("#REF!")
                sheet = s.substring(i + 1, end).replace("''", "'"); i = end + 2
            } else {
                val m = Regex("""[A-Za-z_][\w.]*!""").find(s, i)
                if (m != null && m.range.first == i) { sheet = m.value.dropLast(1); i = m.range.last + 1 }
            }
            // Columnas enteras: A:A, $B:$D
            Regex("""(\$?[A-Za-z]{1,3}):(\$?[A-Za-z]{1,3})(?![\w(.$])""").find(s, i)?.takeIf { it.range.first == i }?.let { m ->
                val a = XlsxBook.columnIndex(m.groupValues[1].removePrefix("$").uppercase()); val b = XlsxBook.columnIndex(m.groupValues[2].removePrefix("$").uppercase())
                i = m.range.last + 1
                return range(sheet, minOf(a, b), 0, maxOf(a, b), size(sheet).second - 1)
            }
            val word = Regex("""[\p{L}_$][\w\p{L}.$]*""").find(s, i)?.takeIf { it.range.first == i }?.value
                ?: throw FormulaError("#NAME?")
            i += word.length
            if (sheet == null && peek("(")) { i++; return call(word.uppercase().removePrefix("_XLFN.")) }
            val ref = parseRef(word) ?: run {
                return when (word.uppercase()) { "TRUE" -> FValue.Bool(true); "FALSE" -> FValue.Bool(false); else -> {
                    val def = names(word)?.takeIf { depth < 20 } ?: throw FormulaError("#NAME?")
                    FormulaEvaluator(cellValue, date1904, names, size, depth + 1, subtotalSkips, rangeCache).evaluate(def)
                } }
            }
            if (peek(":")) {
                i++
                val word2 = Regex("""[A-Za-z$][\w$]*""").find(s, i)?.takeIf { it.range.first == i }?.value ?: throw FormulaError("#REF!")
                i += word2.length
                val ref2 = parseRef(word2) ?: throw FormulaError("#REF!")
                val (c1, c2) = minOf(ref.first, ref2.first) to maxOf(ref.first, ref2.first)
                val (r1, r2) = minOf(ref.second, ref2.second) to maxOf(ref.second, ref2.second)
                return range(sheet, c1, r1, c2, r2)
            }
            return cellValue(sheet, ref.first, ref.second)
        }

        private fun range(sheet: String?, c1: Int, r1: Int, c2: Int, r2: Int): FValue {
            if ((r2 - r1 + 1).toLong() * (c2 - c1 + 1) > 200_000) throw FormulaError("#REF!")
            if (inSubtotal == 0) return rangeCache(sheet, c1, r1, c2, r2) { FValue.Range((r1..r2).map { r -> (c1..c2).map { c -> cellValue(sheet, c, r) } }) }
            return FValue.Range((r1..r2).map { r -> (c1..c2).map { c -> if (inSubtotal > 0 && subtotalSkips(sheet, c, r)) FValue.Empty else cellValue(sheet, c, r) } })
        }

        private fun args(): List<FValue> {
            val out = ArrayList<FValue>()
            if (eat(")")) return out
            while (true) {
                ws()
                out.add(if (peek(",") || peek(")")) FValue.Empty else expr())
                if (eat(",")) continue
                if (eat(")")) return out
                throw FormulaError("#VALUE!")
            }
        }

        private fun call(name: String): FValue {
            // SI / SI.ERROR evalúan todos sus argumentos (suficiente para hojas normales)
            if (name == "SUBTOTAL") inSubtotal++
            val a = try { args() } finally { if (name == "SUBTOTAL") inSubtotal-- }
            return Functions.apply(name, a, date1904)
        }
    }

    companion object {
        /** "B12" o "$B$12" -> (columna, fila) desde 0. */
        fun parseRef(word: String): Pair<Int, Int>? {
            val m = Regex("""^\$?([A-Za-z]{1,3})\$?(\d+)$""").matchEntire(word) ?: return null
            val col = XlsxBook.columnIndex(m.groupValues[1].uppercase())
            val row = m.groupValues[2].toInt() - 1
            if (col < 0 || col > 16383 || row < 0 || row > 1048575) return null
            return col to row
        }

        fun num(v: FValue): Double = when (v) {
            is FValue.Num -> v.v
            is FValue.Bool -> if (v.v) 1.0 else 0.0
            is FValue.Empty -> 0.0
            is FValue.Str -> OfficeLocale.parse(v.v) ?: throw FormulaError("#VALUE!")
            is FValue.Err -> throw FormulaError(v.code)
            is FValue.Range -> v.flat.firstOrNull()?.let { num(it) } ?: 0.0
        }

        fun text(v: FValue): String = when (v) {
            is FValue.Num -> formatNumber(v.v)
            is FValue.Str -> v.v
            is FValue.Bool -> if (v.v) "VERDADERO" else "FALSO"
            is FValue.Empty -> ""
            is FValue.Err -> throw FormulaError(v.code)
            is FValue.Range -> v.flat.firstOrNull()?.let { text(it) } ?: ""
        }

        fun formatNumber(d: Double): String =
            if (abs(d) < 1e15 && d == floor(d)) d.toLong().toString()
            else "%.10g".format(java.util.Locale.ROOT, d).let { if ('e' in it) it else it.trimEnd('0').trimEnd('.') }

        private inline fun num1(a: FValue, f: (Double) -> Double): FValue =
            if (a is FValue.Err) a else FValue.Num(f(num(a)))

        private inline fun num2(a: FValue, b: FValue, f: (Double, Double) -> Double): FValue = when {
            a is FValue.Err -> a
            b is FValue.Err -> b
            else -> FValue.Num(f(num(a), num(b))).let { if (it.v.isNaN() || it.v.isInfinite()) FValue.Err("#NUM!") else it }
        }

        fun compare(a: FValue, b: FValue, op: String): Boolean {
            if (a is FValue.Err) throw FormulaError(a.code)
            if (b is FValue.Err) throw FormulaError(b.code)
            val c: Int = if ((a is FValue.Num || a is FValue.Empty || a is FValue.Bool) && (b is FValue.Num || b is FValue.Empty || b is FValue.Bool)) {
                num(a).compareTo(num(b))
            } else text(a).lowercase().compareTo(text(b).lowercase())
            return when (op) { "=" -> c == 0; "<>" -> c != 0; "<" -> c < 0; ">" -> c > 0; "<=" -> c <= 0; else -> c >= 0 }
        }
    }

    private object Functions {
        private fun numbers(args: List<FValue>, countText: Boolean = false): List<Double> = args.flatMap { a ->
            when (a) {
                is FValue.Range -> a.flat.mapNotNull { v -> when (v) { is FValue.Num -> v.v; is FValue.Err -> throw FormulaError(v.code); else -> null } }
                is FValue.Empty -> emptyList()
                else -> listOf(num(a))
            }
        }

        private fun all(args: List<FValue>) = args.flatMap { if (it is FValue.Range) it.flat else listOf(it) }

        /** Criterios tipo ">5", "<>0", "Café". */
        /** Prepara el criterio una sola vez para compararlo con muchas celdas. */
        private fun matcher(criterion: FValue): (FValue) -> Boolean {
            val c = text(criterion)
            val op = listOf("<=", ">=", "<>", "=", "<", ">").firstOrNull { c.startsWith(it) }
            val rhsText = if (op != null) c.removePrefix(op) else c
            val rhs: FValue = OfficeLocale.parse(rhsText)?.let { FValue.Num(it) } ?: FValue.Str(rhsText)
            // Comodines * y ? (como en Excel)
            if ((op == null || op == "=" || op == "<>") && rhs is FValue.Str && (rhsText.contains('*') || rhsText.contains('?'))) {
                val rx = wildcard(rhsText)
                return { v ->
                    if (v is FValue.Empty && rhsText.isNotEmpty() && op == null) false
                    else { val m = rx.matches(if (v is FValue.Empty) "" else text(v)); if (op == "<>") !m else m }
                }
            }
            return { v ->
                if (v is FValue.Empty && rhsText.isNotEmpty() && op == null) false
                else if (op == null || op == "=") when {      // lo más común, sin excepciones de por medio
                    v is FValue.Num && rhs is FValue.Num -> v.v == rhs.v
                    v is FValue.Str && rhs is FValue.Str -> v.v.equals(rhs.v, ignoreCase = true)
                    else -> runCatching { compare(v, rhs, "=") }.getOrDefault(false)
                } else runCatching { compare(v, rhs, op) }.getOrDefault(false)
            }
        }

        private fun round(x: Double, digits: Int): Double {
            val f = 10.0.pow(digits)
            return (abs(x) * f + 1e-9).let { floor(it + 0.5) } / f * (if (x < 0) -1 else 1)
        }

        fun apply(name: String, a: List<FValue>, date1904: Boolean): FValue = when (name) {
            "SUM" -> FValue.Num(numbers(a).sum())
            "AVERAGE" -> numbers(a).let { if (it.isEmpty()) FValue.Err("#DIV/0!") else FValue.Num(it.average()) }
            "COUNT" -> FValue.Num(all(a).count { it is FValue.Num }.toDouble())
            "COUNTA" -> FValue.Num(all(a).count { it !is FValue.Empty && !(it is FValue.Str && it.v.isEmpty()) }.toDouble())
            "MAX" -> FValue.Num(numbers(a).maxOrNull() ?: 0.0)
            "MIN" -> FValue.Num(numbers(a).minOrNull() ?: 0.0)
            "PRODUCT" -> FValue.Num(numbers(a).fold(1.0) { x, y -> x * y })
            "IF" -> {
                val cond = a.getOrNull(0) ?: throw FormulaError("#VALUE!")
                if (cond is FValue.Err) cond
                else if (num(cond) != 0.0) a.getOrElse(1) { FValue.Bool(true) } else a.getOrElse(2) { FValue.Bool(false) }
            }
            "IFERROR" -> a.getOrNull(0)?.takeIf { it !is FValue.Err } ?: a.getOrElse(1) { FValue.Str("") }
            "AND" -> FValue.Bool(all(a).filter { it !is FValue.Empty }.all { num(it) != 0.0 })
            "OR" -> FValue.Bool(all(a).filter { it !is FValue.Empty }.any { num(it) != 0.0 })
            "NOT" -> FValue.Bool(num(a[0]) == 0.0)
            "ROUND" -> FValue.Num(round(num(a[0]), num(a.getOrElse(1) { FValue.Num(0.0) }).toInt()))
            "INT" -> FValue.Num(floor(num(a[0])))
            "ABS" -> FValue.Num(abs(num(a[0])))
            "SQRT" -> num(a[0]).let { if (it < 0) FValue.Err("#NUM!") else FValue.Num(sqrt(it)) }
            "POWER" -> FValue.Num(num(a[0]).pow(num(a[1])))
            "MOD" -> num(a[1]).let { d -> if (d == 0.0) FValue.Err("#DIV/0!") else FValue.Num(num(a[0]) - d * floor(num(a[0]) / d)) }
            "PI" -> FValue.Num(Math.PI)
            "CONCATENATE", "CONCAT" -> FValue.Str(all(a).joinToString("") { text(it) })
            "UPPER" -> FValue.Str(text(a[0]).uppercase())
            "LOWER" -> FValue.Str(text(a[0]).lowercase())
            "LEN" -> FValue.Num(text(a[0]).length.toDouble())
            "TRIM" -> FValue.Str(text(a[0]).trim().replace(Regex(" +"), " "))
            "LEFT" -> FValue.Str(text(a[0]).take(num(a.getOrElse(1) { FValue.Num(1.0) }).toInt()))
            "RIGHT" -> FValue.Str(text(a[0]).takeLast(num(a.getOrElse(1) { FValue.Num(1.0) }).toInt()))
            "MID" -> text(a[0]).let { t -> val st = num(a[1]).toInt() - 1; FValue.Str(t.drop(st.coerceAtLeast(0)).take(num(a[2]).toInt())) }
            "SUMIF" -> {
                val range = (a[0] as? FValue.Range)?.flat ?: listOf(a[0])
                val sumRange = (a.getOrNull(2) as? FValue.Range)?.flat ?: range
                FValue.Num(range.indices.let { ix -> val ok = matcher(a[1]); ix.filter { ok(range[it]) } }.sumOf { (sumRange.getOrNull(it) as? FValue.Num)?.v ?: 0.0 })
            }
            "COUNTIF" -> {
                val range = (a[0] as? FValue.Range)?.flat ?: listOf(a[0])
                FValue.Num(matcher(a[1]).let { ok -> range.count { ok(it) } }.toDouble())
            }
            "AVERAGEIF" -> {
                val range = (a[0] as? FValue.Range)?.flat ?: listOf(a[0])
                val avgRange = (a.getOrNull(2) as? FValue.Range)?.flat ?: range
                val vals = range.indices.let { ix -> val ok = matcher(a[1]); ix.filter { ok(range[it]) } }.mapNotNull { (avgRange.getOrNull(it) as? FValue.Num)?.v }
                if (vals.isEmpty()) FValue.Err("#DIV/0!") else FValue.Num(vals.average())
            }
            "VLOOKUP" -> {
                val table = a[1] as? FValue.Range ?: throw FormulaError("#VALUE!")
                val col = num(a[2]).toInt() - 1
                val exact = a.getOrNull(3)?.let { num(it) == 0.0 } ?: false
                val key = a[0]
                val rowIdx = if (exact) table.cells.indexOfFirst { r -> r.isNotEmpty() && runCatching { compare(r[0], key, "=") }.getOrDefault(false) }
                else table.cells.indexOfLast { r -> r.isNotEmpty() && r[0] !is FValue.Empty && runCatching { compare(r[0], key, "<=") }.getOrDefault(false) }
                if (rowIdx < 0) FValue.Err("#N/A") else table.cells[rowIdx].getOrNull(col) ?: FValue.Err("#REF!")
            }
            "TODAY" -> FValue.Num(serial(LocalDate.now().atStartOfDay(), date1904).let { floor(it) })
            "NOW" -> FValue.Num(serial(LocalDateTime.now(), date1904))
            else -> extra(name, a, date1904)
        }

        // ---------------------------------------------------------- más funciones de Excel

        private fun range(v: FValue?): List<List<FValue>> = when (v) {
            is FValue.Range -> v.cells
            null -> emptyList()
            else -> listOf(listOf(v))
        }
        private fun flat(v: FValue?): List<FValue> = if (v is FValue.Range) v.flat else range(v).flatten()
        private fun numsOf(v: FValue?): List<Double> = flat(v).mapNotNull { (it as? FValue.Num)?.v }
        private fun int(v: FValue?, def: Int = 0): Int = v?.takeIf { it !is FValue.Empty }?.let { num(it).toInt() } ?: def
        private fun dbl(v: FValue?, def: Double = 0.0): Double = v?.takeIf { it !is FValue.Empty }?.let { num(it) } ?: def
        private fun bool(v: FValue?, def: Boolean): Boolean = v?.takeIf { it !is FValue.Empty }?.let { num(it) != 0.0 } ?: def
        private fun numOrErr(d: Double): FValue = if (d.isNaN() || d.isInfinite()) FValue.Err("#NUM!") else FValue.Num(d)

        /** Filas que cumplen todos los pares (rango, criterio) de los argumentos desde [from]. */
        private fun criteriaMask(a: List<FValue>, from: Int): BooleanArray? {
            var mask: BooleanArray? = null
            var i = from
            while (i + 1 < a.size) {
                val r = flat(a[i]); val c = a[i + 1]
                val m = mask ?: BooleanArray(r.size) { true }.also { mask = it }
                matcher(c).let { ok -> for (k in m.indices) if (m[k] && (k >= r.size || !ok(r[k]))) m[k] = false }
                i += 2
            }
            return mask
        }

        private fun dateOf(serial: Double, d1904: Boolean): LocalDateTime {
            val base = if (d1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
            return base.plusSeconds((serial * 86400 + 0.5).toLong())
        }
        private fun dateArg(v: FValue, d1904: Boolean): LocalDateTime = when (v) {
            is FValue.Str -> parseDate(v.v)?.atStartOfDay() ?: throw FormulaError("#VALUE!")
            else -> dateOf(num(v), d1904)
        }
        private fun parseDate(t: String): LocalDate? {
            val s = t.trim()
            for (p in listOf("d/M/yyyy", "d-M-yyyy", "yyyy-M-d", "d/M/yy", "d.M.yyyy")) {
                runCatching { return LocalDate.parse(s, java.time.format.DateTimeFormatter.ofPattern(p)) }
            }
            return null
        }
        private fun dayNum(d: LocalDateTime, d1904: Boolean) = floor(serial(d, d1904))

        private fun lookupIndex(key: FValue, list: List<FValue>, mode: Int): Int = when (mode) {
            0 -> list.indexOfFirst { v ->
                val k = text(key)
                if (key is FValue.Str && (k.contains('*') || k.contains('?'))) wildcard(k).matches(text(v))
                else runCatching { compare(v, key, "=") }.getOrDefault(false)
            }
            1 -> list.indexOfLast { v -> v !is FValue.Empty && runCatching { compare(v, key, "<=") }.getOrDefault(false) }
            else -> list.indexOfLast { v -> v !is FValue.Empty && runCatching { compare(v, key, ">=") }.getOrDefault(false) }
        }
        private fun wildcard(p: String) = Regex(p.split('*').joinToString(".*") { part -> part.split('?').joinToString(".") { Regex.escape(it) } },
            RegexOption.IGNORE_CASE)

        private fun variance(x: List<Double>, sample: Boolean): Double {
            if (x.size < (if (sample) 2 else 1)) throw FormulaError("#DIV/0!")
            val m = x.average()
            return x.sumOf { (it - m) * (it - m) } / (x.size - if (sample) 1 else 0)
        }
        private fun percentile(x: List<Double>, p: Double): Double {
            if (x.isEmpty() || p < 0 || p > 1) throw FormulaError("#NUM!")
            val s = x.sorted(); val h = (s.size - 1) * p
            val lo = floor(h).toInt(); val hi = minOf(lo + 1, s.size - 1)
            return s[lo] + (h - lo) * (s[hi] - s[lo])
        }
        private fun regression(ys: List<FValue>, xs: List<FValue>): Pair<Double, Double> {
            val pairs = ys.indices.mapNotNull { i -> val y = ys[i] as? FValue.Num; val x = xs.getOrNull(i) as? FValue.Num; if (x != null && y != null) x.v to y.v else null }
            if (pairs.size < 2) throw FormulaError("#DIV/0!")
            val mx = pairs.map { it.first }.average(); val my = pairs.map { it.second }.average()
            val sxx = pairs.sumOf { (it.first - mx) * (it.first - mx) }
            if (sxx == 0.0) throw FormulaError("#DIV/0!")
            val slope = pairs.sumOf { (it.first - mx) * (it.second - my) } / sxx
            return slope to (my - slope * mx)
        }

        private fun pmt(r: Double, n: Double, pv: Double, fv: Double, type: Int): Double =
            if (r == 0.0) -(pv + fv) / n else -(r * (pv * (1 + r).pow(n) + fv)) / ((1 + r * type) * ((1 + r).pow(n) - 1))
        private fun fvOf(r: Double, n: Double, p: Double, pv: Double, type: Int): Double =
            if (r == 0.0) -(pv + p * n) else -(pv * (1 + r).pow(n) + p * (1 + r * type) * ((1 + r).pow(n) - 1) / r)
        private fun ipmt(r: Double, per: Int, n: Double, pv: Double, fv: Double, type: Int): Double {
            val p = pmt(r, n, pv, fv, type)
            if (per == 1 && type == 1) return 0.0
            val balance = fvOf(r, (per - 1).toDouble(), p, pv, type)
            return (if (type == 1) (balance - p) else balance) * r
        }

        private fun textFormat(v: FValue, fmt: String, d1904: Boolean): String {
            val f = fmt.lowercase()
            val isDate = Regex("[dmyah]").containsMatchIn(f.replace(Regex("\"[^\"]*\""), "")) && !f.contains('0') && !f.contains('#')
            if (isDate) {
                val dt = dateArg(v, d1904)
                val es = Locale("es", "ES")
                var out = fmt
                val tokens = listOf("dddd" to "EEEE", "ddd" to "EEE", "dd" to "dd", "d" to "d", "mmmm" to "MMMM", "mmm" to "MMM",
                    "mm" to "MM", "m" to "M", "yyyy" to "yyyy", "aaaa" to "yyyy", "yy" to "yy", "aa" to "yy", "hh" to "HH", "ss" to "ss")
                // Se convierte token a token a un patrón de Java
                val sb = StringBuilder(); var i = 0
                val low = out.lowercase()
                while (i < out.length) {
                    val t = tokens.firstOrNull { low.startsWith(it.first, i) }
                    if (t != null) {
                        // "mm" detrás de "hh:" son minutos
                        val minutes = t.first == "mm" && sb.endsWith(":")
                        sb.append(if (minutes) "mm" else t.second); i += t.first.length
                    } else { val ch = out[i]; if (ch.isLetter()) sb.append('\'').append(ch).append('\'') else sb.append(ch); i++ }
                }
                out = dt.format(java.time.format.DateTimeFormatter.ofPattern(sb.toString(), es))
                return out
            }
            val d = num(v)
            val pct = fmt.contains('%')
            val body = fmt.replace(Regex("\"[^\"]*\""), "")
            // El último separador es el decimal, salvo que sea de miles ("#,##0")
            val lastSep = body.indexOfLast { it == '.' || it == ',' }
            val tail = if (lastSep >= 0) body.substring(lastSep + 1).takeWhile { it == '0' || it == '#' } else ""
            val both = body.contains('.') && body.contains(',')
            val onlyThousands = lastSep >= 0 && !both && tail.length == 3 && body.substring(0, lastSep).contains('#')
            val decimals = if (onlyThousands) 0 else tail.length
            val grouping = onlyThousands || both
            val pattern = (if (grouping) "#,##0" else "0".repeat(body.substring(0, if (lastSep >= 0 && !onlyThousands) lastSep else body.length).count { it == '0' }.coerceAtLeast(1))) +
                (if (decimals > 0) "." + tail else "")
            val n = java.text.DecimalFormat(pattern, OfficeLocale.symbols()).apply { roundingMode = java.math.RoundingMode.HALF_UP }
                .format(java.math.BigDecimal(if (pct) d * 100 else d).round(java.math.MathContext(15)))
            val prefix = Regex("^\"([^\"]*)\"").find(fmt)?.groupValues?.get(1) ?: if (fmt.startsWith("$")) "$" else ""
            val suffix = Regex("\"([^\"]*)\"$").find(fmt)?.groupValues?.get(1) ?: if (fmt.trim().endsWith("€")) " €" else ""
            return prefix + n + (if (pct) "%" else "") + suffix
        }

        private fun roman(n0: Int): String {
            if (n0 < 0 || n0 > 3999) throw FormulaError("#VALUE!")
            var n = n0; val sb = StringBuilder()
            val v = intArrayOf(1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1)
            val s = arrayOf("M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I")
            for (i in v.indices) while (n >= v[i]) { sb.append(s[i]); n -= v[i] }
            return sb.toString()
        }

        private fun extra(name: String, a: List<FValue>, d1904: Boolean): FValue = when (name) {
            // Búsqueda
            "XLOOKUP" -> {
                val look = flat(a[1]); val ret = range(a[2]); val key = a[0]
                val m = int(a.getOrNull(4), 0); val backwards = int(a.getOrNull(5), 1) == -1
                fun eq(v: FValue) = if (m == 2 && key is FValue.Str) wildcard(key.v).matches(text(v)) else runCatching { compare(v, key, "=") }.getOrDefault(false)
                var idx = if (backwards) look.indexOfLast { eq(it) } else look.indexOfFirst { eq(it) }
                if (idx < 0 && (m == -1 || m == 1)) {
                    // Exacto o el siguiente menor / mayor
                    val cands = look.indices.filter { i -> look[i] !is FValue.Empty && runCatching { compare(look[i], key, if (m == -1) "<" else ">") }.getOrDefault(false) }
                    idx = cands.maxWithOrNull { x, y -> runCatching { if (compare(look[x], look[y], "<")) -1 else if (compare(look[x], look[y], ">")) 1 else 0 }.getOrDefault(0) * (if (m == -1) 1 else -1) } ?: -1
                }
                if (idx < 0) a.getOrNull(3)?.takeIf { it !is FValue.Empty } ?: FValue.Err("#N/A")
                else if (ret.size == 1) ret[0].getOrNull(idx) ?: FValue.Err("#REF!")          // rango horizontal
                else ret.getOrNull(idx)?.let { row -> if (row.size == 1) row[0] else FValue.Range(listOf(row)) } ?: FValue.Err("#REF!")
            }
            "HLOOKUP" -> {
                val t = range(a[1]); val rowN = int(a[2]) - 1
                val exact = a.getOrNull(3)?.let { num(it) == 0.0 } ?: false
                val idx = lookupIndex(a[0], t.firstOrNull().orEmpty(), if (exact) 0 else 1)
                if (idx < 0) FValue.Err("#N/A") else t.getOrNull(rowN)?.getOrNull(idx) ?: FValue.Err("#REF!")
            }
            "INDEX" -> {
                val t = range(a[0]); var r = int(a.getOrNull(1), 0); var c = int(a.getOrNull(2), 0)
                if (t.size == 1 && a.size == 2) { c = r; r = 1 }                                  // INDICE(fila; n)
                if (r == 0 && c == 0) FValue.Err("#VALUE!")
                else if (r == 0) FValue.Range(t.map { listOf(it.getOrNull(c - 1) ?: FValue.Err("#REF!")) })
                else if (c == 0 && t.firstOrNull()?.size ?: 0 > 1) FValue.Range(listOf(t.getOrNull(r - 1) ?: throw FormulaError("#REF!")))
                else t.getOrNull(r - 1)?.getOrNull(maxOf(c, 1) - 1) ?: FValue.Err("#REF!")
            }
            "MATCH" -> {
                val l = flat(a[1]); val type = int(a.getOrNull(2), 1)
                val idx = lookupIndex(a[0], l, when (type) { 0 -> 0; -1 -> -1; else -> 1 })
                if (idx < 0) FValue.Err("#N/A") else FValue.Num(idx + 1.0)
            }
            "LOOKUP" -> {
                val l = flat(a[1]); val ret = a.getOrNull(2)?.let { flat(it) } ?: l
                val idx = lookupIndex(a[0], l, 1)
                if (idx < 0) FValue.Err("#N/A") else ret.getOrNull(idx) ?: FValue.Err("#N/A")
            }
            "CHOOSE" -> a.getOrNull(int(a[0])) ?: FValue.Err("#VALUE!")
            "ROWS" -> FValue.Num(range(a[0]).size.toDouble())
            "COLUMNS" -> FValue.Num((range(a[0]).firstOrNull()?.size ?: 0).toDouble())
            // Lógicas
            "IFS" -> {
                var res: FValue = FValue.Err("#N/A"); var i = 0
                while (i + 1 < a.size) { if (a[i] is FValue.Err) { res = a[i]; break }; if (num(a[i]) != 0.0) { res = a[i + 1]; break }; i += 2 }
                res
            }
            "SWITCH" -> {
                var res: FValue? = null; var i = 1
                while (i + 1 < a.size) { if (runCatching { compare(a[0], a[i], "=") }.getOrDefault(false)) { res = a[i + 1]; break }; i += 2 }
                res ?: if (a.size % 2 == 0) a.last() else FValue.Err("#N/A")
            }
            "IFNA" -> if ((a[0] as? FValue.Err)?.code == "#N/A") a.getOrElse(1) { FValue.Str("") } else a[0]
            "XOR" -> FValue.Bool(a.flatMap { flat(it) }.filter { it !is FValue.Empty }.count { num(it) != 0.0 } % 2 == 1)
            "TRUE" -> FValue.Bool(true)
            "FALSE" -> FValue.Bool(false)
            // Matemáticas
            "SUMIFS", "AVERAGEIFS", "MAXIFS", "MINIFS" -> {
                val target = flat(a[0]); val mask = criteriaMask(a, 1) ?: BooleanArray(target.size) { true }
                val vals = target.indices.filter { it < mask.size && mask[it] }.mapNotNull { (target[it] as? FValue.Num)?.v }
                when (name) {
                    "SUMIFS" -> FValue.Num(vals.sum())
                    "AVERAGEIFS" -> if (vals.isEmpty()) FValue.Err("#DIV/0!") else FValue.Num(vals.average())
                    "MAXIFS" -> FValue.Num(vals.maxOrNull() ?: 0.0)
                    else -> FValue.Num(vals.minOrNull() ?: 0.0)
                }
            }
            "COUNTIFS" -> FValue.Num((criteriaMask(a, 0)?.count { it } ?: 0).toDouble())
            "SUMPRODUCT" -> {
                val lists = a.map { flat(it) }
                val n = lists.minOf { it.size }
                FValue.Num((0 until n).sumOf { i -> lists.fold(1.0) { acc, l -> acc * ((l[i] as? FValue.Num)?.v ?: 0.0) } })
            }
            "SUBTOTAL" -> {
                val code = int(a[0]) % 100
                val rest = a.drop(1)
                val fn = when (code) { 1 -> "AVERAGE"; 2 -> "COUNT"; 3 -> "COUNTA"; 4 -> "MAX"; 5 -> "MIN"; 6 -> "PRODUCT"; 7 -> "STDEV"; 8 -> "STDEV.P"
                    9 -> "SUM"; 10 -> "VAR"; 11 -> "VAR.P"; else -> throw FormulaError("#VALUE!") }
                apply(fn, rest, d1904)
            }
            "ROUNDUP", "ROUNDDOWN" -> {
                val x = num(a[0]); val f = 10.0.pow(int(a.getOrNull(1), 0))
                val y = abs(x) * f
                FValue.Num((if (name == "ROUNDUP") kotlin.math.ceil(y - 1e-9) else floor(y + 1e-9)) / f * (if (x < 0) -1 else 1))
            }
            "MROUND" -> { val m = num(a[1]); if (m == 0.0) FValue.Num(0.0) else FValue.Num(round(num(a[0]) / m, 0) * m) }
            "CEILING", "CEILING.MATH" -> { val m = dbl(a.getOrNull(1), 1.0); if (m == 0.0) FValue.Num(0.0) else FValue.Num(kotlin.math.ceil(num(a[0]) / m - 1e-12) * m) }
            "FLOOR", "FLOOR.MATH" -> { val m = dbl(a.getOrNull(1), 1.0); if (m == 0.0) FValue.Err("#DIV/0!") else FValue.Num(floor(num(a[0]) / m + 1e-12) * m) }
            "TRUNC" -> { val f = 10.0.pow(int(a.getOrNull(1), 0)); FValue.Num(kotlin.math.truncate(num(a[0]) * f) / f) }
            "QUOTIENT" -> num(a[1]).let { if (it == 0.0) FValue.Err("#DIV/0!") else FValue.Num(kotlin.math.truncate(num(a[0]) / it)) }
            "SIGN" -> FValue.Num(kotlin.math.sign(num(a[0])))
            "EXP" -> numOrErr(kotlin.math.exp(num(a[0])))
            "LN" -> num(a[0]).let { if (it <= 0) FValue.Err("#NUM!") else FValue.Num(kotlin.math.ln(it)) }
            "LOG" -> num(a[0]).let { if (it <= 0) FValue.Err("#NUM!") else FValue.Num(kotlin.math.ln(it) / kotlin.math.ln(dbl(a.getOrNull(1), 10.0))) }
            "LOG10" -> num(a[0]).let { if (it <= 0) FValue.Err("#NUM!") else FValue.Num(kotlin.math.log10(it)) }
            "FACT" -> int(a[0]).let { n -> if (n < 0) FValue.Err("#NUM!") else FValue.Num((1..n).fold(1.0) { x, y -> x * y }) }
            "COMBIN" -> { val n = int(a[0]); val k = int(a[1]); if (k < 0 || k > n) FValue.Err("#NUM!") else FValue.Num((1..k).fold(1.0) { acc, i -> acc * (n - k + i) / i }.let { Math.round(it).toDouble() }) }
            "GCD", "LCM" -> {
                val xs = a.flatMap { numsOf(it) }.map { abs(it.toLong()) }
                fun g(x: Long, y: Long): Long = if (y == 0L) x else g(y, x % y)
                FValue.Num(if (name == "GCD") xs.fold(0L) { x, y -> g(x, y) }.toDouble()
                    else xs.fold(1L) { x, y -> if (x == 0L || y == 0L) 0L else x / g(x, y) * y }.toDouble())
            }
            "RAND" -> FValue.Num(Math.random())
            "RANDBETWEEN" -> { val lo = kotlin.math.ceil(num(a[0])).toLong(); val hi = floor(num(a[1])).toLong(); FValue.Num((lo + (Math.random() * (hi - lo + 1)).toLong()).toDouble()) }
            "SUMSQ" -> FValue.Num(a.flatMap { numsOf(it) }.sumOf { it * it })
            "SIN" -> FValue.Num(kotlin.math.sin(num(a[0])))
            "COS" -> FValue.Num(kotlin.math.cos(num(a[0])))
            "TAN" -> FValue.Num(kotlin.math.tan(num(a[0])))
            "RADIANS" -> FValue.Num(Math.toRadians(num(a[0])))
            "DEGREES" -> FValue.Num(Math.toDegrees(num(a[0])))
            "ROMAN" -> FValue.Str(roman(int(a[0])))
            // Estadísticas
            "MEDIAN" -> a.flatMap { numsOf(it) }.let { if (it.isEmpty()) FValue.Err("#NUM!") else FValue.Num(percentile(it, 0.5)) }
            "MODE", "MODE.SNGL" -> a.flatMap { numsOf(it) }.groupingBy { it }.eachCount().filter { it.value > 1 }
                .maxByOrNull { it.value }?.key?.let { FValue.Num(it) } ?: FValue.Err("#N/A")
            "STDEV", "STDEV.S" -> FValue.Num(sqrt(variance(a.flatMap { numsOf(it) }, true)))
            "STDEV.P", "STDEVP" -> FValue.Num(sqrt(variance(a.flatMap { numsOf(it) }, false)))
            "VAR", "VAR.S" -> FValue.Num(variance(a.flatMap { numsOf(it) }, true))
            "VAR.P", "VARP" -> FValue.Num(variance(a.flatMap { numsOf(it) }, false))
            "LARGE", "SMALL" -> {
                val x = numsOf(a[0]).let { if (name == "LARGE") it.sortedDescending() else it.sorted() }
                x.getOrNull(int(a[1]) - 1)?.let { FValue.Num(it) } ?: FValue.Err("#NUM!")
            }
            "RANK", "RANK.EQ" -> {
                val v = num(a[0]); val x = numsOf(a[1])
                if (v !in x) FValue.Err("#N/A")
                else FValue.Num(1.0 + if (int(a.getOrNull(2), 0) == 0) x.count { it > v } else x.count { it < v })
            }
            "COUNTBLANK" -> FValue.Num(flat(a[0]).count { it is FValue.Empty || (it is FValue.Str && it.v.isEmpty()) }.toDouble())
            "PERCENTILE", "PERCENTILE.INC" -> FValue.Num(percentile(numsOf(a[0]), num(a[1])))
            "QUARTILE", "QUARTILE.INC" -> int(a[1]).let { q -> if (q !in 0..4) FValue.Err("#NUM!") else FValue.Num(percentile(numsOf(a[0]), q / 4.0)) }
            "CORREL" -> {
                val xs = flat(a[0]); val ys = flat(a[1])
                val p = xs.indices.mapNotNull { i -> val x = xs[i] as? FValue.Num; val y = ys.getOrNull(i) as? FValue.Num; if (x != null && y != null) x.v to y.v else null }
                if (p.size < 2) FValue.Err("#DIV/0!") else {
                    val mx = p.map { it.first }.average(); val my = p.map { it.second }.average()
                    val num = p.sumOf { (it.first - mx) * (it.second - my) }
                    val den = sqrt(p.sumOf { (it.first - mx).pow(2) } * p.sumOf { (it.second - my).pow(2) })
                    if (den == 0.0) FValue.Err("#DIV/0!") else FValue.Num(num / den)
                }
            }
            "SLOPE" -> FValue.Num(regression(flat(a[0]), flat(a[1])).first)
            "INTERCEPT" -> FValue.Num(regression(flat(a[0]), flat(a[1])).second)
            "FORECAST", "FORECAST.LINEAR" -> regression(flat(a[1]), flat(a[2])).let { (m, b) -> FValue.Num(m * num(a[0]) + b) }
            "AVERAGEA" -> a.flatMap { flat(it) }.filter { it !is FValue.Empty }.map { if (it is FValue.Num) it.v else if (it is FValue.Bool && it.v) 1.0 else 0.0 }
                .let { if (it.isEmpty()) FValue.Err("#DIV/0!") else FValue.Num(it.average()) }
            // Texto
            "TEXTJOIN" -> {
                val sep = text(a[0]); val skip = bool(a.getOrNull(1), true)
                FValue.Str(a.drop(2).flatMap { flat(it) }.map { text(it) }.filter { !skip || it.isNotEmpty() }.joinToString(sep))
            }
            "PROPER" -> FValue.Str(text(a[0]).lowercase().split(Regex("(?<=[^\\p{L}])|(?=[^\\p{L}])")).joinToString("") { it.replaceFirstChar { c -> c.titlecase() } })
            "SUBSTITUTE" -> {
                val t = text(a[0]); val old = text(a[1]); val new = text(a[2]); val n = int(a.getOrNull(3), 0)
                if (old.isEmpty()) FValue.Str(t)
                else if (n <= 0) FValue.Str(t.replace(old, new))
                else {
                    var idx = -1; var k = 0
                    while (k < n) { idx = t.indexOf(old, idx + 1); if (idx < 0) break; k++ }
                    FValue.Str(if (idx < 0) t else t.substring(0, idx) + new + t.substring(idx + old.length))
                }
            }
            "REPLACE" -> { val t = text(a[0]); val st = (int(a[1]) - 1).coerceIn(0, t.length); val n = int(a[2]).coerceAtLeast(0)
                FValue.Str(t.substring(0, st) + text(a[3]) + t.substring(minOf(t.length, st + n))) }
            "FIND", "SEARCH" -> {
                val what = text(a[0]); val t = text(a[1]); val from = (int(a.getOrNull(2), 1) - 1).coerceAtLeast(0)
                val idx = if (name == "FIND") t.indexOf(what, from)
                    else if (what.contains('*') || what.contains('?')) wildcard(what).find(t, from)?.range?.first ?: -1
                    else t.indexOf(what, from, ignoreCase = true)
                if (idx < 0) FValue.Err("#VALUE!") else FValue.Num(idx + 1.0)
            }
            "REPT" -> FValue.Str(text(a[0]).repeat(int(a[1]).coerceIn(0, 32767)))
            "TEXT" -> FValue.Str(textFormat(a[0], text(a[1]), d1904))
            "VALUE" -> when (val v = a[0]) {
                is FValue.Num -> v
                else -> text(v).trim().let { t ->
                    val body = t.removeSuffix("%").trim().removePrefix("$").removeSuffix("€")
                    OfficeLocale.parse(body)?.let { FValue.Num(if (t.endsWith("%")) it / 100 else it) }
                        ?: parseDate(t)?.let { FValue.Num(dayNum(it.atStartOfDay(), d1904)) } ?: FValue.Err("#VALUE!")
                }
            }
            "EXACT" -> FValue.Bool(text(a[0]) == text(a[1]))
            "CHAR" -> FValue.Str(int(a[0]).toChar().toString())
            "CODE" -> text(a[0]).firstOrNull()?.let { FValue.Num(it.code.toDouble()) } ?: FValue.Err("#VALUE!")
            "CLEAN" -> FValue.Str(text(a[0]).filter { it.code >= 32 })
            "FIXED" -> FValue.Str(java.text.DecimalFormat((if (bool(a.getOrNull(2), false)) "0" else "#,##0") + int(a.getOrNull(1), 2).let { if (it > 0) "." + "0".repeat(it) else "" },
                OfficeLocale.symbols()).format(num(a[0])))
            "TEXTBEFORE", "TEXTAFTER" -> {
                val t = text(a[0]); val sep = text(a[1]); val n = int(a.getOrNull(2), 1)
                var idx = -1
                if (n >= 1) { var k = 0; while (k < n) { idx = t.indexOf(sep, idx + 1); if (idx < 0) break; k++ } } else idx = t.lastIndexOf(sep)
                if (idx < 0) a.getOrNull(5)?.takeIf { it !is FValue.Empty } ?: FValue.Err("#N/A")
                else FValue.Str(if (name == "TEXTBEFORE") t.substring(0, idx) else t.substring(idx + sep.length))
            }
            // Fecha y hora
            "DATE" -> {
                val y = int(a[0]).let { if (it < 1900) it + 1900 else it }
                val d = LocalDate.of(y, 1, 1).plusMonths(int(a[1]) - 1L).plusDays(int(a[2]) - 1L)
                FValue.Num(dayNum(d.atStartOfDay(), d1904))
            }
            "YEAR" -> FValue.Num(dateArg(a[0], d1904).year.toDouble())
            "MONTH" -> FValue.Num(dateArg(a[0], d1904).monthValue.toDouble())
            "DAY" -> FValue.Num(dateArg(a[0], d1904).dayOfMonth.toDouble())
            "HOUR" -> FValue.Num(dateArg(a[0], d1904).hour.toDouble())
            "MINUTE" -> FValue.Num(dateArg(a[0], d1904).minute.toDouble())
            "SECOND" -> FValue.Num(dateArg(a[0], d1904).second.toDouble())
            "TIME" -> FValue.Num(((num(a[0]) * 3600 + num(a[1]) * 60 + num(a[2])) / 86400.0).let { it - floor(it) })
            "WEEKDAY" -> {
                val dow = dateArg(a[0], d1904).dayOfWeek.value                 // lunes = 1 … domingo = 7
                FValue.Num(when (int(a.getOrNull(1), 1)) { 2 -> dow; 3 -> dow - 1; else -> dow % 7 + 1 }.toDouble())
            }
            "WEEKNUM" -> {
                val d = dateArg(a[0], d1904).toLocalDate()
                val startMonday = int(a.getOrNull(1), 1) == 2
                val jan1 = d.withDayOfYear(1)
                val offset = if (startMonday) jan1.dayOfWeek.value - 1 else jan1.dayOfWeek.value % 7
                FValue.Num(((d.dayOfYear - 1 + offset) / 7 + 1).toDouble())
            }
            "EDATE" -> FValue.Num(dayNum(dateArg(a[0], d1904).plusMonths(int(a[1]).toLong()), d1904))
            "EOMONTH" -> FValue.Num(dayNum(dateArg(a[0], d1904).plusMonths(int(a[1]).toLong()).let { it.withDayOfMonth(it.toLocalDate().lengthOfMonth()) }, d1904))
            "DATEDIF" -> {
                val s = dateArg(a[0], d1904).toLocalDate(); val e = dateArg(a[1], d1904).toLocalDate()
                if (e.isBefore(s)) FValue.Err("#NUM!") else FValue.Num(when (text(a[2]).uppercase()) {
                    "Y" -> ChronoUnit.YEARS.between(s, e); "M" -> ChronoUnit.MONTHS.between(s, e); "D" -> ChronoUnit.DAYS.between(s, e)
                    "YM" -> ChronoUnit.MONTHS.between(s, e) % 12
                    "MD" -> ChronoUnit.DAYS.between(s.plusMonths(ChronoUnit.MONTHS.between(s, e)), e)
                    "YD" -> ChronoUnit.DAYS.between(s.plusYears(ChronoUnit.YEARS.between(s, e)), e)
                    else -> throw FormulaError("#NUM!")
                }.toDouble())
            }
            "DAYS" -> FValue.Num(floor(num(a[0])) - floor(num(a[1])))
            "NETWORKDAYS" -> {
                val s = dateArg(a[0], d1904).toLocalDate(); val e = dateArg(a[1], d1904).toLocalDate()
                val holidays = numsOf(a.getOrNull(2)).map { dateOf(it, d1904).toLocalDate() }.toSet()
                val (lo, hi) = if (s <= e) s to e else e to s
                var n = 0; var d = lo
                while (!d.isAfter(hi)) { if (d.dayOfWeek.value <= 5 && d !in holidays) n++; d = d.plusDays(1) }
                FValue.Num((if (s <= e) n else -n).toDouble())
            }
            "WORKDAY" -> {
                var d = dateArg(a[0], d1904).toLocalDate(); var left = int(a[1])
                val holidays = numsOf(a.getOrNull(2)).map { dateOf(it, d1904).toLocalDate() }.toSet()
                val step = if (left >= 0) 1L else -1L
                while (left != 0) { d = d.plusDays(step); if (d.dayOfWeek.value <= 5 && d !in holidays) left -= step.toInt() }
                FValue.Num(dayNum(d.atStartOfDay(), d1904))
            }
            "DATEVALUE" -> parseDate(text(a[0]))?.let { FValue.Num(dayNum(it.atStartOfDay(), d1904)) } ?: FValue.Err("#VALUE!")
            // Información
            "ISBLANK" -> FValue.Bool(a[0] is FValue.Empty)
            "ISNUMBER" -> FValue.Bool(a[0] is FValue.Num)
            "ISTEXT" -> FValue.Bool(a[0] is FValue.Str)
            "ISERROR" -> FValue.Bool(a[0] is FValue.Err)
            "ISNA" -> FValue.Bool((a[0] as? FValue.Err)?.code == "#N/A")
            "ISLOGICAL" -> FValue.Bool(a[0] is FValue.Bool)
            "ISEVEN" -> FValue.Bool(kotlin.math.truncate(num(a[0])).toLong() % 2 == 0L)
            "ISODD" -> FValue.Bool(kotlin.math.truncate(num(a[0])).toLong() % 2 != 0L)
            "NA" -> FValue.Err("#N/A")
            // Finanzas
            "PMT" -> numOrErr(pmt(num(a[0]), num(a[1]), num(a[2]), dbl(a.getOrNull(3)), int(a.getOrNull(4))))
            "IPMT" -> numOrErr(ipmt(num(a[0]), int(a[1]), num(a[2]), num(a[3]), dbl(a.getOrNull(4)), int(a.getOrNull(5))))
            "PPMT" -> numOrErr(pmt(num(a[0]), num(a[2]), num(a[3]), dbl(a.getOrNull(4)), int(a.getOrNull(5))) -
                ipmt(num(a[0]), int(a[1]), num(a[2]), num(a[3]), dbl(a.getOrNull(4)), int(a.getOrNull(5))))
            "FV" -> numOrErr(fvOf(num(a[0]), num(a[1]), num(a[2]), dbl(a.getOrNull(3)), int(a.getOrNull(4))))
            "PV" -> {
                val r = num(a[0]); val n = num(a[1]); val p = num(a[2]); val fv = dbl(a.getOrNull(3)); val t = int(a.getOrNull(4))
                numOrErr(if (r == 0.0) -(fv + p * n) else -(fv + p * (1 + r * t) * ((1 + r).pow(n) - 1) / r) / (1 + r).pow(n))
            }
            "NPER" -> {
                val r = num(a[0]); val p = num(a[1]); val pv = num(a[2]); val fv = dbl(a.getOrNull(3)); val t = int(a.getOrNull(4))
                numOrErr(if (r == 0.0) -(pv + fv) / p else kotlin.math.ln((p * (1 + r * t) - fv * r) / (p * (1 + r * t) + pv * r)) / kotlin.math.ln(1 + r))
            }
            "RATE" -> {
                val n = num(a[0]); val p = num(a[1]); val pv = num(a[2]); val fv = dbl(a.getOrNull(3)); val t = int(a.getOrNull(4))
                var r = dbl(a.getOrNull(5), 0.1)
                fun f(x: Double) = if (abs(x) < 1e-12) pv + p * n + fv else pv * (1 + x).pow(n) + p * (1 + x * t) * ((1 + x).pow(n) - 1) / x + fv
                var ok = false
                for (it in 0 until 100) { val y = f(r); val d = (f(r + 1e-6) - y) / 1e-6; if (d == 0.0) break; val nr = r - y / d; if (abs(nr - r) < 1e-10) { r = nr; ok = true; break }; r = nr }
                if (ok) FValue.Num(r) else FValue.Err("#NUM!")
            }
            "NPV" -> { val r = num(a[0]); FValue.Num(a.drop(1).flatMap { numsOf(it) }.foldIndexed(0.0) { i, acc, v -> acc + v / (1 + r).pow(i + 1) }) }
            "IRR" -> {
                val cf = numsOf(a[0]); var r = dbl(a.getOrNull(1), 0.1)
                fun f(x: Double) = cf.foldIndexed(0.0) { i, acc, v -> acc + v / (1 + x).pow(i) }
                var ok = false
                for (it in 0 until 100) { val y = f(r); val d = (f(r + 1e-6) - y) / 1e-6; if (d == 0.0) break; val nr = r - y / d; if (abs(nr - r) < 1e-10) { r = nr; ok = true; break }; r = nr }
                if (ok) FValue.Num(r) else FValue.Err("#NUM!")
            }
            "SLN" -> num(a[2]).let { if (it == 0.0) FValue.Err("#DIV/0!") else FValue.Num((num(a[0]) - num(a[1])) / it) }
            else -> FValue.Err("#NAME?")
        }

        private fun serial(dt: LocalDateTime, date1904: Boolean): Double {
            val base = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
            val secs = ChronoUnit.SECONDS.between(base, dt)
            return (secs / 86400.0 * 1e6).roundToLong() / 1e6
        }
    }
}
