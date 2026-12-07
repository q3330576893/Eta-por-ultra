package io.github.mangi.eta.data

/** LIKE 模式转义：用户输入里的 % _ \ 按字面量匹配，配合 SQL 里的 ESCAPE '\' 使用。 */
internal fun String.escapeLikePattern(): String =
    replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
