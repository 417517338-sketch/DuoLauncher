package com.mycompany.iduo

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * Compose 的 `Modifier.semantics { }` lambda 本身不是 @Composable，不能在块里直接调用
 * stringResource。这些扩展在 Compose 作用域先把文案解析成字符串，再写进语义属性。
 */
@Composable
internal fun Modifier.localizedContentDescription(description: String, mergeDescendants: Boolean = false): Modifier =
    semantics(mergeDescendants = mergeDescendants) { contentDescription = description }

@Composable
internal fun Modifier.localizedStateDescription(description: String): Modifier =
    semantics { stateDescription = description }

@Composable
internal fun Modifier.localizedLongClickLabel(label: String, action: () -> Boolean): Modifier =
    semantics { onLongClick(label) { action() } }

/**
 * 资料标签（Personal / Work）是持久化的数据值，展示时按当前语言渲染，不改动已保存的数据。
 */
@Composable
internal fun profileLabelForDisplay(label: String): String = when (label) {
    "Personal" -> stringResource(R.string.profile_personal)
    "Work" -> stringResource(R.string.profile_work)
    else -> label
}
