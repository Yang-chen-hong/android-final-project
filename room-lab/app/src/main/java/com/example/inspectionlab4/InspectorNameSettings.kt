package com.example.inspectionlab4

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 巡检员设置区：只调整视觉层级，DataStore 读写与原有 testTag、文案保持不变。
 */
@Composable
fun InspectorNameSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val savedName by remember(context) {
        InspectorNameStore.observe(context)
    }.collectAsState(initial = "读取中…")
    var inputName by rememberSaveable { mutableStateOf("") }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "当前巡检员：$savedName",
            style = MaterialTheme.typography.titleMedium,
            color = AppColors.TextPrimary,
            modifier = Modifier.fillMaxWidth().testTag("saved_inspector_name"),
        )
        OutlinedTextField(
            value = inputName,
            onValueChange = { inputName = it },
            label = { Text("输入巡检员姓名") },
            leadingIcon = {
                Icon(
                    painterResource(R.drawable.ic_person),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = AppColors.TextTertiary,
                )
            },
            singleLine = true,
            shape = RoundedCornerShape(AppDimens.FieldCorner),
            colors = appFieldColors(),
            modifier = Modifier.fillMaxWidth().testTag("inspector_name_input"),
        )
        PrimaryButton(
            text = "保存姓名",
            enabled = inputName.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("save_inspector_name"),
            onClick = {
                scope.launch { InspectorNameStore.save(context, inputName) }
            },
        )
    }
}
