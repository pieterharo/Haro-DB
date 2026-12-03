package com.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.app.db.QueryResult
import com.app.ui.theme.AppColors
import com.app.ui.theme.MonospaceFont

private data class SelectedCell(
    val rowIndex: Int,
    val columnName: String,
    val value: String?
)

@Composable
fun DataGrid(
    result: QueryResult,
    modifier: Modifier = Modifier
) {
    var selectedCell by remember(result) { mutableStateOf<SelectedCell?>(null) }
    val hScroll = rememberScrollState()

    Column(modifier = modifier.fillMaxSize()) {
        if (!result.isResultSet) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AppColors.Surface)
                    .padding(16.dp)
            ) {
                Text(
                    text = "Query executed in ${result.executionTimeMs} ms. Affected rows: ${result.affectedRows ?: 0}.",
                    color = AppColors.Secondary,
                    fontFamily = MonospaceFont,
                    fontSize = 13.sp
                )
            }
            return@Column
        }

        if (result.columns.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().background(AppColors.Surface),
                contentAlignment = Alignment.Center
            ) {
                Text("No columns returned.", color = AppColors.TextSecondary, fontSize = 13.sp)
            }
            return@Column
        }

        val colWidth = 170.dp

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(AppColors.Surface)
                .horizontalScroll(hScroll)
        ) {
            // Header row
            Row(
                modifier = Modifier
                    .background(AppColors.SurfaceElevated)
                    .border(1.dp, AppColors.Border)
                    .padding(vertical = 7.dp)
            ) {
                Box(
                    modifier = Modifier.width(52.dp).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    Text(
                        "#",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AppColors.TextMuted,
                        fontFamily = MonospaceFont
                    )
                }
                result.columns.forEach { col ->
                    Box(
                        modifier = Modifier
                            .width(colWidth)
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = col,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AppColors.Primary,
                            fontFamily = MonospaceFont,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Virtualized rows
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                itemsIndexed(result.rows) { rowIdx, row ->
                    val rowBg = if (rowIdx % 2 == 0) AppColors.Surface else AppColors.Background
                    Row(
                        modifier = Modifier
                            .background(rowBg)
                            .padding(vertical = 5.dp)
                    ) {
                        Box(
                            modifier = Modifier.width(52.dp).padding(horizontal = 8.dp),
                            contentAlignment = Alignment.CenterEnd
                        ) {
                            Text(
                                text = (rowIdx + 1).toString(),
                                fontSize = 11.sp,
                                color = AppColors.TextMuted,
                                fontFamily = MonospaceFont
                            )
                        }
                        row.forEachIndexed { colIdx, cellValue ->
                            val colName = result.columns.getOrElse(colIdx) { "col_$colIdx" }
                            val isSelected = selectedCell?.rowIndex == rowIdx && selectedCell?.columnName == colName
                            Box(
                                modifier = Modifier
                                    .width(colWidth)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (isSelected) AppColors.Primary.copy(alpha = 0.22f) else rowBg)
                                    .clickable {
                                        selectedCell = SelectedCell(rowIdx, colName, cellValue)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                if (cellValue == null) {
                                    Text(
                                        text = "NULL",
                                        fontSize = 11.sp,
                                        fontStyle = FontStyle.Italic,
                                        color = AppColors.TextMuted,
                                        fontFamily = MonospaceFont
                                    )
                                } else {
                                    Text(
                                        text = cellValue,
                                        fontSize = 12.sp,
                                        color = AppColors.TextPrimary,
                                        fontFamily = MonospaceFont,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = AppColors.Border.copy(alpha = 0.45f))
                }
            }
        }

        // Inline cell inspector
        selectedCell?.let { cell ->
            HorizontalDivider(color = AppColors.Border)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.SurfaceElevated)
                    .padding(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cell Inspector • Row ${cell.rowIndex + 1} • ${cell.columnName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = AppColors.Primary
                    )
                    TextButton(onClick = { selectedCell = null }) {
                        Text("Close", fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        text = cell.value ?: "NULL",
                        fontFamily = MonospaceFont,
                        fontSize = 12.sp,
                        color = if (cell.value == null) AppColors.TextMuted else AppColors.TextPrimary,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
