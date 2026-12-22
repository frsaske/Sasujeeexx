package com.termuxagent.ui.workspace

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class JavaRunResult(
    val output: String,
    val errors: List<String>,
    val classes: List<String>,
    val methods: List<String>,
    val imports: List<String>,
    val stepsExecuted: Int
)

object JavaBasicRunner {

    private const val MAX_STEPS = 5000
    private const val MAX_DEPTH = 48

    private class BreakSignal : RuntimeException()
    private class ContinueSignal : RuntimeException()
    private class ReturnSignal(val value: Any?) : RuntimeException()

    private data class MethodDef(
        val name: String,
        val params: List<String>,
        val body: String
    )

    fun run(source: String): JavaRunResult {
        val cleaned = stripComments(source)
        val imports = Regex("""(?m)^\s*import\s+([^;]+);""")
            .findAll(cleaned)
            .map { it.groupValues[1].trim() }
            .toList()
        val classes = Regex("""\b(?:class|interface|enum|record)\s+([A-Za-z_]\w*)""")
            .findAll(cleaned)
            .map { it.groupValues[1] }
            .toList()

        val methods = extractMethods(cleaned)
        val methodSignatures = methods.map { "${it.name}(${it.params.joinToString(", ")})" }
        val methodMap = methods.associateBy { it.name }

        val out = StringBuilder()
        val errors = mutableListOf<String>()
        var steps = 0

        fun tick() {
            steps++
            if (steps > MAX_STEPS) {
                error("Execution stopped: exceeded $MAX_STEPS steps (possible infinite loop)")
            }
        }

        val mainMethod = methodMap["main"]
        val entryBody = mainMethod?.body ?: if (classes.isEmpty()) cleaned else null

        if (entryBody == null) {
            errors.add("No main(String[] args) method found to run.")
            return JavaRunResult("", errors, classes, methodSignatures, imports, 0)
        }

        val globalEnv = mutableMapOf<String, Any?>()

        fun evalBlock(block: String, env: MutableMap<String, Any?>, depth: Int) {
            val stmts = splitStatements(block)
            for (stmt in stmts) {
                tick()
                execStatement(stmt, env, depth, methodMap, out, ::tick, ::evalBlock)
            }
        }

        try {
            evalBlock(entryBody, globalEnv, 0)
        } catch (_: ReturnSignal) {
            // normal return from main
        } catch (t: Throwable) {
            errors.add(t.message ?: t::class.simpleName ?: "Execution error")
        }

        return JavaRunResult(
            output = out.toString(),
            errors = errors,
            classes = classes,
            methods = methodSignatures,
            imports = imports,
            stepsExecuted = steps
        )
    }

    private fun execStatement(
        rawStmt: String,
        env: MutableMap<String, Any?>,
        depth: Int,
        methods: Map<String, MethodDef>,
        out: StringBuilder,
        tick: () -> Unit,
        evalBlock: (String, MutableMap<String, Any?>, Int) -> Unit
    ) {
        val stmt = rawStmt.trim()
        if (stmt.isEmpty() || stmt == ";") return

        if (stmt.startsWith("{") && stmt.endsWith("}")) {
            val childEnv = env.toMutableMap()
            evalBlock(stmt.substring(1, stmt.length - 1), childEnv, depth)
            syncBack(env, childEnv)
            return
        }

        if (stmt == "break" || stmt == "break;") throw BreakSignal()
        if (stmt == "continue" || stmt == "continue;") throw ContinueSignal()

        if (stmt.startsWith("return")) {
            val expr = stmt.removePrefix("return").trim().removeSuffix(";").trim()
            val value = if (expr.isEmpty()) null else evalExpr(expr, env, depth, methods, out, tick, evalBlock)
            throw ReturnSignal(value)
        }

        // if / else if / else
        if (stmt.startsWith("if") && (stmt.length == 2 || stmt[2].isWhitespace() || stmt[2] == '(')) {
            execIf(stmt, env, depth, methods, out, tick, evalBlock)
            return
        }

        // while
        if (stmt.startsWith("while") && (stmt.length == 5 || stmt[5].isWhitespace() || stmt[5] == '(')) {
            val (cond, rest) = extractParenAndRest(stmt.removePrefix("while").trim())
            val body = unwrapBraces(rest)
            while (asBoolean(evalExpr(cond, env, depth, methods, out, tick, evalBlock))) {
                tick()
                try {
                    val loopEnv = env.toMutableMap()
                    evalBlock(body, loopEnv, depth)
                    syncBack(env, loopEnv)
                } catch (_: BreakSignal) {
                    break
                } catch (_: ContinueSignal) {
                    continue
                }
            }
            return
        }

        // for (init; cond; update)
        if (stmt.startsWith("for") && (stmt.length == 3 || stmt[3].isWhitespace() || stmt[3] == '(')) {
            val (header, rest) = extractParenAndRest(stmt.removePrefix("for").trim())
            val parts = splitTopLevel(header, ';')
            if (parts.size == 3) {
                val body = unwrapBraces(rest)
                val loopEnv = env.toMutableMap()
                if (parts[0].isNotBlank()) {
                    execStatement(parts[0] + ";", loopEnv, depth, methods, out, tick, evalBlock)
                }
                while (parts[1].isBlank() || asBoolean(evalExpr(parts[1], loopEnv, depth, methods, out, tick, evalBlock))) {
                    tick()
                    try {
                        val iterEnv = loopEnv.toMutableMap()
                        evalBlock(body, iterEnv, depth)
                        syncBack(loopEnv, iterEnv)
                    } catch (_: BreakSignal) {
                        break
                    } catch (_: ContinueSignal) {
                        // run update then continue
                    }
                    if (parts[2].isNotBlank()) {
                        for (u in splitTopLevel(parts[2], ',')) {
                            execStatement(u + ";", loopEnv, depth, methods, out, tick, evalBlock)
                        }
                    }
                }
                syncBack(env, loopEnv)
                return
            }
        }

        val clean = stmt.removeSuffix(";").trim()

        // System.out.println / print / printf
        if (clean.startsWith("System.out.println(") && clean.endsWith(")")) {
            val inner = clean.substring("System.out.println(".length, clean.length - 1).trim()
            if (inner.isEmpty()) {
                out.append('\n')
            } else {
                val v = evalExpr(inner, env, depth, methods, out, tick, evalBlock)
                out.append(formatValue(v)).append('\n')
            }
            return
        }
        if (clean.startsWith("System.out.print(") && clean.endsWith(")")) {
            val inner = clean.substring("System.out.print(".length, clean.length - 1).trim()
            if (inner.isNotEmpty()) {
                val v = evalExpr(inner, env, depth, methods, out, tick, evalBlock)
                out.append(formatValue(v))
            }
            return
        }
        if (clean.startsWith("System.out.printf(") && clean.endsWith(")")) {
            val inner = clean.substring("System.out.printf(".length, clean.length - 1).trim()
            val args = splitTopLevel(inner, ',').map { evalExpr(it, env, depth, methods, out, tick, evalBlock) }
            if (args.isNotEmpty()) {
                val fmt = formatValue(args[0]).replace("%n", "\n")
                val formatted = runCatching {
                    String.format(fmt, *args.drop(1).toTypedArray())
                }.getOrElse { fmt }
                out.append(formatted)
            }
            return
        }

        // Increment / decrement
        val incDec = Regex("""^(?:\+\+([A-Za-z_]\w*)|([A-Za-z_]\w*)\+\+|--([A-Za-z_]\w*)|([A-Za-z_]\w*)--)$""")
            .matchEntire(clean)
        if (incDec != null) {
            val isInc = clean.contains("++")
            val name = incDec.groupValues.drop(1).first { it.isNotEmpty() }
            val cur = env[name]
            if (cur is Number) {
                env[name] = if (cur is Double || cur is Float) {
                    cur.toDouble() + if (isInc) 1.0 else -1.0
                } else {
                    cur.toLong() + if (isInc) 1L else -1L
                }
            }
            return
        }

        // Variable declaration (with optional final)
        val declRegex = Regex("""^(?:final\s+)?(int|long|double|float|boolean|char|String|var)(?:\[\])?\s+(.+)$""")
        val declMatch = declRegex.matchEntire(clean)
        if (declMatch != null) {
            val declPart = declMatch.groupValues[2]
            for (piece in splitTopLevel(declPart, ',')) {
                val eq = findTopLevelOperator(piece, "=")
                if (eq >= 0) {
                    val name = piece.substring(0, eq).trim().removeSuffix("[]").trim()
                    val rhs = piece.substring(eq + 1).trim()
                    env[name] = evalExpr(rhs, env, depth, methods, out, tick, evalBlock)
                } else {
                    val name = piece.trim()
                    if (name.isNotEmpty()) env[name] = null
                }
            }
            return
        }

        // Compound assignment
        for (op in listOf("+=", "-=", "*=", "/=", "%=")) {
            val idx = findTopLevelOperator(clean, op)
            if (idx > 0) {
                val name = clean.substring(0, idx).trim()
                val rhs = evalExpr(clean.substring(idx + 2).trim(), env, depth, methods, out, tick, evalBlock)
                val lhs = env[name]
                env[name] = when (op) {
                    "+=" -> applyPlus(lhs, rhs)
                    "-=" -> applyNumeric(lhs, rhs) { a, b -> a - b }
                    "*=" -> applyNumeric(lhs, rhs) { a, b -> a * b }
                    "/=" -> applyDiv(lhs, rhs)
                    "%=" -> applyMod(lhs, rhs)
                    else -> rhs
                }
                return
            }
        }

        // Simple assignment
        val eqIdx = findTopLevelAssignment(clean)
        if (eqIdx > 0) {
            val lhs = clean.substring(0, eqIdx).trim()
            val rhs = clean.substring(eqIdx + 1).trim()
            if (lhs.matches(Regex("""[A-Za-z_]\w*"""))) {
                env[lhs] = evalExpr(rhs, env, depth, methods, out, tick, evalBlock)
                return
            }
        }

        // Standalone expression (e.g., method call)
        evalExpr(clean, env, depth, methods, out, tick, evalBlock)
    }

    private fun execIf(
        stmt: String,
        env: MutableMap<String, Any?>,
        depth: Int,
        methods: Map<String, MethodDef>,
        out: StringBuilder,
        tick: () -> Unit,
        evalBlock: (String, MutableMap<String, Any?>, Int) -> Unit
    ) {
        var cursor = stmt.trim()
        while (cursor.isNotEmpty()) {
            if (cursor.startsWith("if")) {
                val (cond, rest) = extractParenAndRest(cursor.removePrefix("if").trim())
                val (branch, after) = extractSingleBlockOrStmt(rest)
                if (asBoolean(evalExpr(cond, env, depth, methods, out, tick, evalBlock))) {
                    val child = env.toMutableMap()
                    evalBlock(unwrapBraces(branch), child, depth)
                    syncBack(env, child)
                    return
                }
                val next = after.trim()
                if (next.startsWith("else")) {
                    cursor = next.removePrefix("else").trim()
                    if (!cursor.startsWith("if")) {
                        val child = env.toMutableMap()
                        evalBlock(unwrapBraces(cursor), child, depth)
                        syncBack(env, child)
                        return
                    }
                } else {
                    return
                }
            } else {
                return
            }
        }
    }

    private fun evalExpr(
        raw: String,
        env: MutableMap<String, Any?>,
        depth: Int,
        methods: Map<String, MethodDef>,
        out: StringBuilder,
        tick: () -> Unit,
        evalBlock: (String, MutableMap<String, Any?>, Int) -> Unit
    ): Any? {
        val expr = stripOuterParens(raw.trim())
        if (expr.isEmpty()) return null

        // String literal
        if (expr.startsWith("\"") && expr.endsWith("\"") && isSingleStringLiteral(expr)) {
            return unescapeString(expr.substring(1, expr.length - 1))
        }
        // Char literal
        if (expr.startsWith("'") && expr.endsWith("'") && expr.length >= 3) {
            return unescapeString(expr.substring(1, expr.length - 1)).firstOrNull() ?: ' '
        }
        if (expr == "true") return true
        if (expr == "false") return false
        if (expr == "null") return null

        // Array literal {1, 2, 3}
        if (expr.startsWith("{") && expr.endsWith("}")) {
            val items = splitTopLevel(expr.substring(1, expr.length - 1), ',')
            return items.map { evalExpr(it, env, depth, methods, out, tick, evalBlock) }
        }

        // Ternary cond ? a : b
        val qIdx = findTopLevelOperator(expr, "?")
        if (qIdx > 0) {
            val colonIdx = findTopLevelOperator(expr.substring(qIdx + 1), ":")
            if (colonIdx > 0) {
                val cond = evalExpr(expr.substring(0, qIdx), env, depth, methods, out, tick, evalBlock)
                return if (asBoolean(cond)) {
                    evalExpr(expr.substring(qIdx + 1, qIdx + 1 + colonIdx), env, depth, methods, out, tick, evalBlock)
                } else {
                    evalExpr(expr.substring(qIdx + 1 + colonIdx + 1), env, depth, methods, out, tick, evalBlock)
                }
            }
        }

        // Binary operators by lowest precedence first (right-to-left scan for left-assoc)
        findLastTopLevelOperator(expr, listOf("||"))?.let { (idx, op) ->
            val l = asBoolean(evalExpr(expr.substring(0, idx), env, depth, methods, out, tick, evalBlock))
            return l || asBoolean(evalExpr(expr.substring(idx + op.length), env, depth, methods, out, tick, evalBlock))
        }
        findLastTopLevelOperator(expr, listOf("&&"))?.let { (idx, op) ->
            val l = asBoolean(evalExpr(expr.substring(0, idx), env, depth, methods, out, tick, evalBlock))
            return l && asBoolean(evalExpr(expr.substring(idx + op.length), env, depth, methods, out, tick, evalBlock))
        }
        findLastTopLevelOperator(expr, listOf("==", "!="))?.let { (idx, op) ->
            val l = evalExpr(expr.substring(0, idx), env, depth, methods, out, tick, evalBlock)
            val r = evalExpr(expr.substring(idx + op.length), env, depth, methods, out, tick, evalBlock)
            val eq = compareEq(l, r)
            return if (op == "==") eq else !eq
        }
        findLastTopLevelOperator(expr, listOf("<=", ">=", "<", ">"))?.let { (idx, op) ->
            val l = asDouble(evalExpr(expr.substring(0, idx), env, depth, methods, out, tick, evalBlock))
            val r = asDouble(evalExpr(expr.substring(idx + op.length), env, depth, methods, out, tick, evalBlock))
            return when (op) {
                "<" -> l < r
                "<=" -> l <= r
                ">" -> l > r
                else -> l >= r
            }
        }
        findLastTopLevelOperator(expr, listOf("+", "-"))?.let { (idx, op) ->
            val l = evalExpr(expr.substring(0, idx), env, depth, methods, out, tick, evalBlock)
            val r = evalExpr(expr.substring(idx + op.length), env, depth, methods, out, tick, evalBlock)
            return if (op == "+") applyPlus(l, r) else applyNumeric(l, r) { a, b -> a - b }
        }
        findLastTopLevelOperator(expr, listOf("*", "/", "%"))?.let { (idx, op) ->
            val l = evalExpr(expr.substring(0, idx), env, depth, methods, out, tick, evalBlock)
            val r = evalExpr(expr.substring(idx + op.length), env, depth, methods, out, tick, evalBlock)
            return when (op) {
                "*" -> applyNumeric(l, r) { a, b -> a * b }
                "/" -> applyDiv(l, r)
                else -> applyMod(l, r)
            }
        }

        // Unary operators
        if (expr.startsWith("!")) {
            return !asBoolean(evalExpr(expr.substring(1), env, depth, methods, out, tick, evalBlock))
        }
        if (expr.startsWith("-") && expr.length > 1) {
            val v = evalExpr(expr.substring(1), env, depth, methods, out, tick, evalBlock)
            return if (v is Double || v is Float) -(v as Number).toDouble() else -(v as? Number ?: 0L).toLong()
        }

        // Number literal
        expr.removeSuffix("L").removeSuffix("l").toLongOrNull()?.let { return it }
        expr.removeSuffix("f").removeSuffix("F").removeSuffix("d").removeSuffix("D").toDoubleOrNull()?.let { return it }

        // Method call (built-in or user-defined)
        val callMatch = Regex("""^([A-Za-z_][\w.]*)\((.*)\)$""", RegexOption.DOT_MATCHES_ALL).matchEntire(expr)
        if (callMatch != null) {
            val target = callMatch.groupValues[1]
            val argList = if (callMatch.groupValues[2].isBlank()) emptyList()
            else splitTopLevel(callMatch.groupValues[2], ',').map {
                evalExpr(it, env, depth, methods, out, tick, evalBlock)
            }

            when (target) {
                "Math.max" -> return max(asDouble(argList.getOrNull(0)), asDouble(argList.getOrNull(1)))
                "Math.min" -> return min(asDouble(argList.getOrNull(0)), asDouble(argList.getOrNull(1)))
                "Math.abs" -> return abs(asDouble(argList.getOrNull(0)))
                "Math.sqrt" -> return sqrt(asDouble(argList.getOrNull(0)))
                "Math.pow" -> return asDouble(argList.getOrNull(0)).pow(asDouble(argList.getOrNull(1)))
                "Math.round" -> return asDouble(argList.getOrNull(0)).roundToLong()
                "Math.floor" -> return floor(asDouble(argList.getOrNull(0)))
                "Math.ceil" -> return ceil(asDouble(argList.getOrNull(0)))
                "Math.random" -> return kotlin.random.Random.nextDouble()
                "Integer.parseInt" -> return formatValue(argList.getOrNull(0)).toLong()
                "Double.parseDouble" -> return formatValue(argList.getOrNull(0)).toDouble()
                "String.valueOf" -> return formatValue(argList.getOrNull(0))
            }

            if (target.contains(".")) {
                val varName = target.substringBeforeLast('.')
                val member = target.substringAfterLast('.')
                val obj = env[varName]
                if (obj is String) {
                    return when (member) {
                        "length" -> obj.length.toLong()
                        "toUpperCase" -> obj.uppercase()
                        "toLowerCase" -> obj.lowercase()
                        "trim" -> obj.trim()
                        "equals" -> obj == formatValue(argList.getOrNull(0))
                        "contains" -> obj.contains(formatValue(argList.getOrNull(0)))
                        "substring" -> {
                            val start = (argList.getOrNull(0) as? Number)?.toInt() ?: 0
                            val end = (argList.getOrNull(1) as? Number)?.toInt()
                            if (end != null) obj.substring(start, end) else obj.substring(start)
                        }
                        else -> null
                    }
                }
            }

            val userMethod = methods[target]
            if (userMethod != null) {
                if (depth >= MAX_DEPTH) error("Max recursion depth ($MAX_DEPTH) exceeded in $target()")
                val fnEnv = mutableMapOf<String, Any?>()
                userMethod.params.forEachIndexed { idx, paramName ->
                    fnEnv[paramName] = argList.getOrNull(idx)
                }
                return try {
                    evalBlock(userMethod.body, fnEnv, depth + 1)
                    null
                } catch (r: ReturnSignal) {
                    r.value
                }
            }
        }

        // Array index access: arr[i]
        val arrMatch = Regex("""^([A-Za-z_]\w*)\[(.+)]$""").matchEntire(expr)
        if (arrMatch != null) {
            val arr = env[arrMatch.groupValues[1]] as? List<*>
            val idx = (evalExpr(arrMatch.groupValues[2], env, depth, methods, out, tick, evalBlock) as? Number)?.toInt() ?: 0
            return arr?.getOrNull(idx)
        }

        // arr.length
        if (expr.endsWith(".length")) {
            val name = expr.removeSuffix(".length")
            val v = env[name]
            if (v is List<*>) return v.size.toLong()
        }

        // Variable lookup
        if (env.containsKey(expr)) return env[expr]

        return expr
    }

    private fun applyPlus(l: Any?, r: Any?): Any? {
        if (l is String || r is String || l is Char || r is Char) {
            return formatValue(l) + formatValue(r)
        }
        return applyNumeric(l, r) { a, b -> a + b }
    }

    private fun applyNumeric(l: Any?, r: Any?, op: (Double, Double) -> Double): Any {
        val dl = (l as? Number)?.toDouble() ?: 0.0
        val dr = (r as? Number)?.toDouble() ?: 0.0
        val res = op(dl, dr)
        return if (l is Double || l is Float || r is Double || r is Float) res else res.toLong()
    }

    private fun applyDiv(l: Any?, r: Any?): Any {
        val isFloat = l is Double || l is Float || r is Double || r is Float
        return if (isFloat) {
            asDouble(l) / asDouble(r)
        } else {
            val denom = (r as? Number)?.toLong() ?: 1L
            if (denom == 0L) error("ArithmeticException: / by zero")
            ((l as? Number)?.toLong() ?: 0L) / denom
        }
    }

    private fun applyMod(l: Any?, r: Any?): Any {
        val denom = (r as? Number)?.toLong() ?: 1L
        if (denom == 0L) error("ArithmeticException: % by zero")
        return ((l as? Number)?.toLong() ?: 0L) % denom
    }

    private fun asDouble(v: Any?): Double = (v as? Number)?.toDouble() ?: 0.0

    private fun asBoolean(v: Any?): Boolean = when (v) {
        is Boolean -> v
        is Number -> v.toDouble() != 0.0
        is String -> v.isNotEmpty()
        else -> v != null
    }

    private fun compareEq(l: Any?, r: Any?): Boolean {
        if (l is Number && r is Number) return l.toDouble() == r.toDouble()
        return l == r
    }

    private fun formatValue(v: Any?): String = when (v) {
        null -> "null"
        is Double -> if (v % 1.0 == 0.0 && abs(v) < 1e12) v.toString() else v.toString()
        else -> v.toString()
    }

    private fun syncBack(parent: MutableMap<String, Any?>, child: Map<String, Any?>) {
        for (key in parent.keys.toList()) {
            if (child.containsKey(key)) parent[key] = child[key]
        }
    }

    private fun stripComments(src: String): String {
        val sb = StringBuilder(src.length)
        var i = 0
        var inStr = false
        var inChar = false
        while (i < src.length) {
            val c = src[i]
            val next = if (i + 1 < src.length) src[i + 1] else '\u0000'
            if (inStr) {
                sb.append(c)
                if (c == '\\' && i + 1 < src.length) {
                    sb.append(next)
                    i += 2
                    continue
                }
                if (c == '"') inStr = false
                i++
            } else if (inChar) {
                sb.append(c)
                if (c == '\\' && i + 1 < src.length) {
                    sb.append(next)
                    i += 2
                    continue
                }
                if (c == '\'') inChar = false
                i++
            } else {
                if (c == '"') {
                    inStr = true
                    sb.append(c)
                    i++
                } else if (c == '\'') {
                    inChar = true
                    sb.append(c)
                    i++
                } else if (c == '/' && next == '/') {
                    while (i < src.length && src[i] != '\n') i++
                } else if (c == '/' && next == '*') {
                    i += 2
                    while (i + 1 < src.length && !(src[i] == '*' && src[i + 1] == '/')) i++
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun extractMethods(src: String): List<MethodDef> {
        val list = mutableListOf<MethodDef>()
        val headerRegex = Regex(
            """(?:public|private|protected|static|final|\s)+[\w<>\[\]]+\s+([A-Za-z_]\w*)\s*\(([^)]*)\)\s*(?:throws\s+[\w,\s]+)?\{"""
        )
        var searchFrom = 0
        while (searchFrom < src.length) {
            val match = headerRegex.find(src, searchFrom) ?: break
            val name = match.groupValues[1]
            val paramsRaw = match.groupValues[2].trim()
            val openBrace = match.range.last
            val closeBrace = findMatchingBrace(src, openBrace)
            if (closeBrace > openBrace) {
                val body = src.substring(openBrace + 1, closeBrace)
                val params = if (paramsRaw.isBlank()) emptyList()
                else paramsRaw.split(',').mapNotNull { p ->
                    p.trim().split(Regex("\\s+")).lastOrNull()?.removeSuffix("[]")?.trim()
                }
                list.add(MethodDef(name, params, body))
                searchFrom = closeBrace + 1
            } else {
                searchFrom = openBrace + 1
            }
        }
        return list
    }

    private fun findMatchingBrace(src: String, openIdx: Int): Int {
        var depth = 0
        var inStr = false
        var inChar = false
        var i = openIdx
        while (i < src.length) {
            val c = src[i]
            if (inStr) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') inStr = false
            } else if (inChar) {
                if (c == '\\') { i += 2; continue }
                if (c == '\'') inChar = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '\'' -> inChar = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun findMatchingParen(src: String, openIdx: Int): Int {
        var depth = 0
        var inStr = false
        var inChar = false
        var i = openIdx
        while (i < src.length) {
            val c = src[i]
            if (inStr) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') inStr = false
            } else if (inChar) {
                if (c == '\\') { i += 2; continue }
                if (c == '\'') inChar = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '\'' -> inChar = true
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun splitStatements(block: String): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        val cur = StringBuilder()
        var paren = 0
        var brace = 0
        var inStr = false
        var inChar = false
        while (i < block.length) {
            val c = block[i]
            if (inStr) {
                cur.append(c)
                if (c == '\\' && i + 1 < block.length) {
                    cur.append(block[i + 1]); i += 2; continue
                }
                if (c == '"') inStr = false
                i++
                continue
            }
            if (inChar) {
                cur.append(c)
                if (c == '\\' && i + 1 < block.length) {
                    cur.append(block[i + 1]); i += 2; continue
                }
                if (c == '\'') inChar = false
                i++
                continue
            }
            when (c) {
                '"' -> { inStr = true; cur.append(c) }
                '\'' -> { inChar = true; cur.append(c) }
                '(' -> { paren++; cur.append(c) }
                ')' -> { paren--; cur.append(c) }
                '{' -> { brace++; cur.append(c) }
                '}' -> {
                    brace--
                    cur.append(c)
                    if (brace == 0 && paren == 0) {
                        val trimmed = cur.toString().trim()
                        val rest = block.substring(i + 1).trimStart()
                        if (!(trimmed.startsWith("if") && rest.startsWith("else"))) {
                            out.add(trimmed)
                            cur.clear()
                        }
                    }
                }
                ';' -> {
                    cur.append(c)
                    if (paren == 0 && brace == 0) {
                        val trimmed = cur.toString().trim()
                        val rest = block.substring(i + 1).trimStart()
                        if (!(trimmed.startsWith("if") && rest.startsWith("else"))) {
                            out.add(trimmed)
                            cur.clear()
                        }
                    }
                }
                else -> cur.append(c)
            }
            i++
        }
        val rem = cur.toString().trim()
        if (rem.isNotEmpty()) out.add(rem)
        return out
    }

    private fun extractParenAndRest(s: String): Pair<String, String> {
        val open = s.indexOf('(')
        if (open < 0) return "" to s
        val close = findMatchingParen(s, open)
        if (close < 0) return "" to s
        return s.substring(open + 1, close).trim() to s.substring(close + 1).trim()
    }

    private fun extractSingleBlockOrStmt(s: String): Pair<String, String> {
        val t = s.trim()
        if (t.startsWith("{")) {
            val close = findMatchingBrace(t, 0)
            if (close > 0) return t.substring(0, close + 1) to t.substring(close + 1).trim()
        }
        val semi = findTopLevelOperator(t, ";")
        return if (semi >= 0) t.substring(0, semi + 1) to t.substring(semi + 1).trim() else t to ""
    }

    private fun unwrapBraces(s: String): String {
        val t = s.trim()
        return if (t.startsWith("{") && t.endsWith("}")) t.substring(1, t.length - 1) else t
    }

    private fun stripOuterParens(s: String): String {
        var cur = s.trim()
        while (cur.startsWith("(") && cur.endsWith(")") && findMatchingParen(cur, 0) == cur.lastIndex) {
            cur = cur.substring(1, cur.length - 1).trim()
        }
        return cur
    }

    private fun splitTopLevel(s: String, sep: Char): List<String> {
        val res = mutableListOf<String>()
        val cur = StringBuilder()
        var paren = 0
        var brace = 0
        var bracket = 0
        var inStr = false
        var inChar = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                cur.append(c)
                if (c == '\\' && i + 1 < s.length) { cur.append(s[i + 1]); i += 2; continue }
                if (c == '"') inStr = false
            } else if (inChar) {
                cur.append(c)
                if (c == '\\' && i + 1 < s.length) { cur.append(s[i + 1]); i += 2; continue }
                if (c == '\'') inChar = false
            } else {
                when (c) {
                    '"' -> { inStr = true; cur.append(c) }
                    '\'' -> { inChar = true; cur.append(c) }
                    '(' -> { paren++; cur.append(c) }
                    ')' -> { paren--; cur.append(c) }
                    '{' -> { brace++; cur.append(c) }
                    '}' -> { brace--; cur.append(c) }
                    '[' -> { bracket++; cur.append(c) }
                    ']' -> { bracket--; cur.append(c) }
                    sep -> if (paren == 0 && brace == 0 && bracket == 0) {
                        res.add(cur.toString().trim())
                        cur.clear()
                    } else cur.append(c)
                    else -> cur.append(c)
                }
            }
            i++
        }
        res.add(cur.toString().trim())
        return res
    }

    private fun findTopLevelOperator(s: String, op: String): Int {
        var paren = 0
        var brace = 0
        var bracket = 0
        var inStr = false
        var inChar = false
        var i = 0
        while (i <= s.length - op.length) {
            val c = s[i]
            if (inStr) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') inStr = false
            } else if (inChar) {
                if (c == '\\') { i += 2; continue }
                if (c == '\'') inChar = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '\'' -> inChar = true
                    '(' -> paren++
                    ')' -> paren--
                    '{' -> brace++
                    '}' -> brace--
                    '[' -> bracket++
                    ']' -> bracket--
                    else -> if (paren == 0 && brace == 0 && bracket == 0 && s.startsWith(op, i)) {
                        return i
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun findTopLevelAssignment(s: String): Int {
        var paren = 0
        var brace = 0
        var bracket = 0
        var inStr = false
        var inChar = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') inStr = false
            } else if (inChar) {
                if (c == '\\') { i += 2; continue }
                if (c == '\'') inChar = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '\'' -> inChar = true
                    '(' -> paren++
                    ')' -> paren--
                    '{' -> brace++
                    '}' -> brace--
                    '[' -> bracket++
                    ']' -> bracket--
                    '=' -> if (paren == 0 && brace == 0 && bracket == 0) {
                        val prev = if (i > 0) s[i - 1] else ' '
                        val next = if (i + 1 < s.length) s[i + 1] else ' '
                        if (prev !in listOf('=', '!', '<', '>', '+', '-', '*', '/', '%') && next != '=') {
                            return i
                        }
                    }
                }
            }
            i++
        }
        return -1
    }

    private fun findLastTopLevelOperator(s: String, ops: List<String>): Pair<Int, String>? {
        var paren = 0
        var brace = 0
        var bracket = 0
        var inStr = false
        var inChar = false
        var best: Pair<Int, String>? = null
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (inStr) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') inStr = false
            } else if (inChar) {
                if (c == '\\') { i += 2; continue }
                if (c == '\'') inChar = false
            } else {
                when (c) {
                    '"' -> inStr = true
                    '\'' -> inChar = true
                    '(' -> paren++
                    ')' -> paren--
                    '{' -> brace++
                    '}' -> brace--
                    '[' -> bracket++
                    ']' -> bracket--
                    else -> if (paren == 0 && brace == 0 && bracket == 0) {
                        for (op in ops) {
                            if (s.startsWith(op, i)) {
                                // Avoid unary +/- at index 0 or right after another operator
                                if ((op == "+" || op == "-") && isUnaryPosition(s, i)) continue
                                // Avoid matching '=' inside '=='/'!='/'<='/'>=' when single char
                                if (op == "<" && s.startsWith("<=", i)) continue
                                if (op == ">" && s.startsWith(">=", i)) continue
                                best = i to op
                                i += op.length - 1
                                break
                            }
                        }
                    }
                }
            }
            i++
        }
        return best
    }

    private fun isUnaryPosition(s: String, idx: Int): Boolean {
        var j = idx - 1
        while (j >= 0 && s[j].isWhitespace()) j--
        if (j < 0) return true
        return s[j] in listOf('(', ',', '=', '+', '-', '*', '/', '%', '&', '|', '!', '<', '>', '?', ':')
    }

    private fun isSingleStringLiteral(expr: String): Boolean {
        var i = 1
        while (i < expr.length - 1) {
            val c = expr[i]
            if (c == '\\') { i += 2; continue }
            if (c == '"') return false
            i++
        }
        return true
    }

    private fun unescapeString(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'r' -> sb.append('\r')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '\'' -> sb.append('\'')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
