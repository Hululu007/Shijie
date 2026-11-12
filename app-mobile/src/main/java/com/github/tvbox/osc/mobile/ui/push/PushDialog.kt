package com.github.tvbox.osc.mobile.ui.push

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType

@Composable
fun PushDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var content by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val confirm = {
        val text = content.trim()
        if (text.isEmpty()) {
            error = "请输入链接"
        } else {
            keyboard?.hide()
            onConfirm(text)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("推送") },
        text = {
            Column {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it; error = null },
                    label = { Text("链接") },
                    placeholder = { Text("输入或粘贴链接") },
                    minLines = 2,
                    maxLines = 4,
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                )
                TextButton(onClick = {
                    val text = runCatching { clipboard.getText()?.text }.getOrNull()
                    if (text.isNullOrBlank()) {
                        error = "剪贴板中没有可用的文字"
                    } else {
                        content = text.trim()
                        error = null
                    }
                }) {
                    Text("粘贴")
                }
            }
            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = { TextButton(onClick = { confirm() }) { Text("确定") } },
    )
}
