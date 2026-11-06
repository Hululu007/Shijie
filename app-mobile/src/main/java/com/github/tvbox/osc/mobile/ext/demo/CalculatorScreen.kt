package com.github.tvbox.osc.mobile.ext.demo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val calculatorKeys = listOf(
    listOf("7", "8", "9", "÷"),
    listOf("4", "5", "6", "×"),
    listOf("1", "2", "3", "-"),
    listOf("0", ".", "(", ")"),
)

@Composable
internal fun CalculatorScreen(bottomPadding: Dp) {
    var expression by rememberSaveable { mutableStateOf("") }
    var result by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun append(value: String) {
        expression += value
        error = null
    }

    fun calculate() {
        if (expression.isBlank()) return
        runCatching { CalculatorEngine.evaluate(expression) }
            .onSuccess {
                result = it
                expression = it
                error = null
            }
            .onFailure { error = it.message ?: "表达式无法计算" }
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 20.dp, top = 24.dp, end = 20.dp)
                .padding(bottom = bottomPadding + 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("独立插件 Demo", style = MaterialTheme.typography.headlineSmall)
            Text(
                "这个页面、状态、计算逻辑和弹窗都来自单独的扩展插件。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = expression,
                onValueChange = { expression = it; error = null },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("表达式") },
                placeholder = { Text("例如 12 × (3 + 4)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                supportingText = { Text(error ?: "支持 +、-、×、÷ 和括号") },
                isError = error != null,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CalculatorButton("清空", Modifier.weight(1f)) {
                    expression = ""
                    error = null
                }
                CalculatorButton("⌫", Modifier.weight(1f)) {
                    if (expression.isNotEmpty()) expression = expression.dropLast(1)
                }
                CalculatorButton("=", Modifier.weight(1f), emphasized = true, onClick = ::calculate)
            }
            calculatorKeys.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEach { key ->
                        CalculatorButton(key, Modifier.weight(1f)) { append(key) }
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                "插件边界：只使用公开扩展 API，不修改本体和 UI 插件。",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }

    result?.let { value ->
        AlertDialog(
            onDismissRequest = { result = null },
            title = { Text("计算结果") },
            text = { Text(value, style = MaterialTheme.typography.headlineMedium) },
            confirmButton = {
                TextButton(onClick = { result = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun CalculatorButton(
    label: String,
    modifier: Modifier,
    emphasized: Boolean = false,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(14.dp),
        colors = if (emphasized) {
            ButtonDefaults.buttonColors()
        } else {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        },
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}
