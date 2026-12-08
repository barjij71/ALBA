package com.alba.gateway.tools

import com.alba.gateway.ToolDescriptor
import com.alba.gateway.ToolResult

/**
 * A safe arithmetic evaluator: numbers, + − * / %, parentheses
 * and unary minus — parsed by hand, never by a script engine,
 * so an expression can do arithmetic and nothing else.
 * Argument: "expression".
 */
object CalculatorTool {

    val descriptor = ToolDescriptor(id = "calc.evaluate", displayName = "Calculator")

    fun evaluate(arguments: Map<String, String>): ToolResult {
        val expression = arguments["expression"]?.takeIf { it.isNotBlank() }
            ?: return ToolResult.Failure("no expression was given")
        return try {
            val value = Parser(expression).parse()
            ToolResult.Success(format(value))
        } catch (e: ArithmeticException) {
            ToolResult.Failure("division by zero")
        } catch (e: IllegalArgumentException) {
            ToolResult.Failure("could not parse the expression: ${e.message}")
        }
    }

    private fun format(value: Double): String =
        if (value == value.toLong().toDouble() && kotlin.math.abs(value) < 1e15) {
            value.toLong().toString()
        } else {
            value.toString()
        }

    private class Parser(private val text: String) {
        private var pos = 0

        fun parse(): Double {
            val value = readExpression()
            skipSpaces()
            if (pos != text.length) fail("unexpected characters at position $pos")
            return value
        }

        private fun readExpression(): Double {
            var value = readTerm()
            while (true) {
                skipSpaces()
                value = when (peek()) {
                    '+' -> {
                        pos++
                        value + readTerm()
                    }
                    '-' -> {
                        pos++
                        value - readTerm()
                    }
                    else -> return value
                }
            }
        }

        private fun readTerm(): Double {
            var value = readFactor()
            while (true) {
                skipSpaces()
                value = when (peek()) {
                    '*' -> {
                        pos++
                        value * readFactor()
                    }
                    '/' -> {
                        pos++
                        val divisor = readFactor()
                        if (divisor == 0.0) throw ArithmeticException("division by zero")
                        value / divisor
                    }
                    '%' -> {
                        pos++
                        val divisor = readFactor()
                        if (divisor == 0.0) throw ArithmeticException("division by zero")
                        value % divisor
                    }
                    else -> return value
                }
            }
        }

        private fun readFactor(): Double {
            skipSpaces()
            return when (val c = peek()) {
                '-' -> {
                    pos++
                    -readFactor()
                }
                '(' -> {
                    pos++
                    val value = readExpression()
                    skipSpaces()
                    if (peek() != ')') fail("missing closing parenthesis")
                    pos++
                    value
                }
                else -> {
                    if (c == null || !(c.isDigit() || c == '.')) {
                        fail("expected a number at position $pos")
                    }
                    readNumber()
                }
            }
        }

        private fun readNumber(): Double {
            val start = pos
            var sawDot = false
            while (pos < text.length && (text[pos].isDigit() || text[pos] == '.')) {
                if (text[pos] == '.') {
                    if (sawDot) fail("malformed number")
                    sawDot = true
                }
                pos++
            }
            return text.substring(start, pos).toDoubleOrNull()
                ?: fail("malformed number")
        }

        private fun peek(): Char? = if (pos < text.length) text[pos] else null

        private fun skipSpaces() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun fail(reason: String): Nothing = throw IllegalArgumentException(reason)
    }
}
