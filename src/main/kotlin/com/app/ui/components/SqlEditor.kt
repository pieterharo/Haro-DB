package com.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.ui.theme.AppColors
import com.app.ui.theme.MonospaceFont

private val SQL_KEYWORDS = setOf(
    "SELECT", "FROM", "WHERE", "AND", "OR", "NOT", "IN", "IS", "NULL",
    "JOIN", "INNER", "LEFT", "RIGHT", "OUTER", "ON", "AS",
    "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
    "CREATE", "ALTER", "DROP", "TABLE", "VIEW", "TRIGGER", "INDEX", "DATABASE",
    "ORDER", "BY", "GROUP", "HAVING", "LIMIT", "OFFSET", "DISTINCT", "ASC", "DESC",
    "SHOW", "DESCRIBE", "EXPLAIN", "PRIMARY", "KEY", "DEFAULT", "IF", "EXISTS"
)

private val TOKEN_REGEX = Regex("('[^']*')|(--[^\\n]*)|\\b([A-Za-z_][A-Za-z0-9_]*)\\b|\\b(\\d+)\\b")

private class SqlSyntaxVisualTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val highlighted = buildAnnotatedString {
            append(raw)
            TOKEN_REGEX.findAll(raw).forEach { match ->
                val range = match.range
                val token = match.value
                when {
                    token.startsWith("'") -> addStyle(
                        SpanStyle(color = Color(0xFF98C379)),
                        range.first,
                        range.last + 1
                    )
                    token.startsWith("--") -> addStyle(
                        SpanStyle(color = AppColors.TextMuted),
                        range.first,
                        range.last + 1
                    )
                    token.uppercase() in SQL_KEYWORDS -> addStyle(
                        SpanStyle(color = Color(0xFF61AFEF), fontWeight = FontWeight.SemiBold),
                        range.first,
                        range.last + 1
                    )
                    token.all(Char::isDigit) -> addStyle(
                        SpanStyle(color = Color(0xFFD19A66)),
                        range.first,
                        range.last + 1
                    )
                }
            }
        }
        return TransformedText(highlighted, OffsetMapping.Identity)
    }
}

@Composable
fun SqlEditor(
    sql: String,
    onSqlChange: (String) -> Unit,
    onRunQuery: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(AppColors.Background, RoundedCornerShape(6.dp))
            .border(1.dp, AppColors.Border, RoundedCornerShape(6.dp))
            .padding(10.dp)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.Enter) {
                    onRunQuery()
                    true
                } else {
                    false
                }
            }
    ) {
        BasicTextField(
            value = sql,
            onValueChange = onSqlChange,
            modifier = Modifier.fillMaxSize(),
            textStyle = TextStyle(
                color = AppColors.TextPrimary,
                fontFamily = MonospaceFont,
                fontSize = 13.sp,
                lineHeight = 20.sp
            ),
            cursorBrush = SolidColor(AppColors.Primary),
            visualTransformation = SqlSyntaxVisualTransformation()
        )
    }
}
