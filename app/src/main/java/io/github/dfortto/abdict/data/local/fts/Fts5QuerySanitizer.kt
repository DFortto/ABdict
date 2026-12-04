// Copyright (c) 2026 DFortto. Licensed under GNU GPLv3.
package io.github.dfortto.abdict.data.local.fts

/**
 * Utilitário para transformar a entrada livre do usuário em uma expressão segura para o operador
 * `MATCH` do SQLite FTS5, prevenindo erros de sintaxe por pontuação ou operadores reservados.
 */
object Fts5QuerySanitizer {

    private val TOKEN_REGEX = Regex("[\\p{L}\\p{N}_-]+")

    /**
     * Converte o texto digitado pelo usuário em uma consulta FTS5 com suporte a busca por prefixo.
     *
     * Exemplo: `"verbete lexical"` -> `"\"verbete\"* AND \"lexical\"*"`
     */
    fun toPrefixMatchQuery(rawInput: String): String {
        val tokens = TOKEN_REGEX.findAll(rawInput.trim())
            .map { it.value.replace("\"", "\"\"") }
            .filter { it.isNotEmpty() }
            .toList()

        if (tokens.isEmpty()) return ""

        return tokens.joinToString(separator = " AND ") { token ->
            "\"$token\"*"
        }
    }

    /**
     * Constrói uma consulta FTS5 ampla usando `OR` entre prefixos, útil como fallback no popup
     * quando o usuário seleciona uma frase inteira em outro app e `AND` não retorna resultados.
     */
    fun toBroadOrMatchQuery(rawInput: String): String {
        val tokens = TOKEN_REGEX.findAll(rawInput.trim())
            .map { it.value.replace("\"", "\"\"") }
            .filter { it.length >= 2 }
            .distinct()
            .take(8)
            .toList()

        if (tokens.isEmpty()) return ""

        return tokens.joinToString(separator = " OR ") { token ->
            "\"$token\"*"
        }
    }
}
