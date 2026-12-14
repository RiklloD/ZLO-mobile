package com.zlo.mobile.feature.thread.markdown

enum class TokenKind { KEYWORD, STRING, COMMENT, NUMBER }

data class SyntaxToken(val start: Int, val end: Int, val kind: TokenKind)

/**
 * Deliberately tiny tokenizer: keywords, strings, comments and numbers only.
 * Linear, allocation-light, and never throws, so it is safe on partial code
 * while a fence is still streaming.
 */
object SyntaxHighlighter {

    /** Above this, tinting is skipped: plain monospace is fine for huge dumps. */
    const val MAX_HIGHLIGHT_CHARS = 24_000

    private val HASH_COMMENT_LANGS = setOf(
        "python", "py", "sh", "bash", "zsh", "shell", "console", "yaml", "yml", "toml", "ruby", "rb",
        "r", "perl", "pl", "dockerfile", "makefile", "make", "ini", "conf", "nix", "elixir", "ex", "fish",
        "powershell", "ps1",
    )
    private val PLAIN_LANGS = setOf("text", "txt", "plain", "plaintext", "log", "diff", "patch", "md", "markdown", "output")
    private val DASH_COMMENT_LANGS = setOf("sql", "lua", "haskell", "hs", "elm")

    private val KEYWORDS = setOf(
        // shared C-family / JVM / JS
        "if", "else", "for", "while", "do", "return", "break", "continue", "switch", "case", "default",
        "try", "catch", "finally", "throw", "throws", "new", "class", "interface", "enum", "struct",
        "public", "private", "protected", "internal", "static", "final", "const", "var", "val", "let",
        "fun", "function", "func", "fn", "def", "import", "from", "export", "package", "module", "use",
        "as", "in", "is", "of", "true", "false", "null", "nil", "None", "True", "False", "undefined",
        "this", "self", "super", "override", "open", "abstract", "data", "object", "sealed", "suspend",
        "async", "await", "yield", "when", "where", "type", "typeof", "instanceof", "void", "int",
        "long", "float", "double", "bool", "boolean", "string", "char", "impl", "trait", "mut", "pub",
        "match", "loop", "mod", "crate", "unsafe", "extends", "implements", "lambda", "with", "pass",
        "raise", "except", "elif", "not", "and", "or", "go", "defer", "chan", "select", "range",
        "echo", "then", "fi", "esac", "done", "until", "function", "local", "export", "readonly",
        "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE", "JOIN", "ON", "AND", "OR", "AS",
        "CREATE", "TABLE", "INTO", "VALUES", "ORDER", "BY", "GROUP", "LIMIT", "NOT", "NULL",
        "select", "where", "insert", "update", "delete", "join", "order", "group", "limit",
    )

    fun tokenize(code: String, language: String?): List<SyntaxToken> {
        if (code.isEmpty() || code.length > MAX_HIGHLIGHT_CHARS) return emptyList()
        val lang = language?.lowercase()?.trim().orEmpty()
        val hashComments = lang in HASH_COMMENT_LANGS
        if (lang in PLAIN_LANGS) return emptyList()
        val dashComments = lang in DASH_COMMENT_LANGS
        val slashComments = !hashComments && !dashComments
        val isJson = lang == "json"
        val keywords = !isJson

        val tokens = ArrayList<SyntaxToken>()
        val n = code.length
        var i = 0
        while (i < n) {
            val c = code[i]
            // Comments
            if (!isJson && slashComments && c == '/' && i + 1 < n && code[i + 1] == '/' &&
                (i == 0 || code[i - 1] != ':') // keep URLs like https:// intact
            ) {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                tokens += SyntaxToken(i, end, TokenKind.COMMENT)
                i = end
                continue
            }
            if (!isJson && slashComments && c == '/' && i + 1 < n && code[i + 1] == '*') {
                val close = code.indexOf("*/", i + 2)
                val end = if (close < 0) n else close + 2
                tokens += SyntaxToken(i, end, TokenKind.COMMENT)
                i = end
                continue
            }
            if (hashComments && c == '#' && (i == 0 || code[i - 1].isWhitespace())) {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                tokens += SyntaxToken(i, end, TokenKind.COMMENT)
                i = end
                continue
            }
            if (dashComments && c == '-' && i + 1 < n && code[i + 1] == '-') {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                tokens += SyntaxToken(i, end, TokenKind.COMMENT)
                i = end
                continue
            }
            // Strings
            if (c == '"' || c == '\'' || c == '`') {
                // Apostrophes inside words (don't, it's) are not string openers.
                if (c == '\'' && i > 0 && code[i - 1].isLetterOrDigit()) {
                    i++
                    continue
                }
                var j = i + 1
                while (j < n) {
                    val ch = code[j]
                    if (ch == '\\') {
                        j += 2
                        continue
                    }
                    if (ch == c) break
                    if (ch == '\n' && c != '`') break
                    j++
                }
                val end = minOf(n, j + 1)
                tokens += SyntaxToken(i, end, TokenKind.STRING)
                i = end
                continue
            }
            // Numbers
            if (c.isDigit() && (i == 0 || !isIdentChar(code[i - 1]))) {
                var j = i + 1
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_')) j++
                tokens += SyntaxToken(i, j, TokenKind.NUMBER)
                i = j
                continue
            }
            // Identifiers / keywords
            if (isIdentStart(c)) {
                var j = i + 1
                while (j < n && isIdentChar(code[j])) j++
                if (keywords || isJson) {
                    val word = code.substring(i, j)
                    val isKeyword = if (isJson) word == "true" || word == "false" || word == "null" else word in KEYWORDS
                    if (isKeyword) tokens += SyntaxToken(i, j, TokenKind.KEYWORD)
                }
                i = j
                continue
            }
            i++
        }
        return tokens
    }

    private fun isIdentStart(c: Char) = c.isLetter() || c == '_' || c == '$'
    private fun isIdentChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '$'
}
