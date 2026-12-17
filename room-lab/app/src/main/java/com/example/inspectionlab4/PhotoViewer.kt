package com.example.inspectionlab4

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 照片查看器（对应 Figma `PhotoViewer`）。
 *
 * - 左右滑动翻页，顶部显示 `n / m`
 * - 底部缩略图条，点击跳页
 * - 可选删除当前照片
 * - 复用现有 `StoredPhoto` 解码逻辑，展示的是真实本地照片
 */
@Composable
fun PhotoViewer(
    names: List<String>,
    startIndex: Int,
    onClose: () -> Unit,
    onDelete: ((String) -> Unit)? = null,
) {
    if (names.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = startIndex.coerceIn(0, names.lastIndex),
        pageCount = { names.size },
    )
    val scope = rememberCoroutineScope()
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    StoredPhoto(
                        name = names[page],
                        description = "现场照片 ${page + 1}",
                        modifier = Modifier.fillMaxSize(),
                        maxSide = 1280,
                        scale = ContentScale.Fit,
                    )
                }
            }

            // 顶部：序号 + 删除 + 关闭
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${pagerState.currentPage + 1} / ${names.size}",
                    style = AppText.num(AppText.ButtonSmall),
                    color = Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (onDelete != null) {
                    IconButton(onClick = { onDelete(names[pagerState.currentPage]) }) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            contentDescription = "删除当前照片",
                            tint = Color.White,
                        )
                    }
                }
                IconButton(onClick = onClose) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = "关闭预览",
                        tint = Color.White,
                    )
                }
            }

            // 底部缩略图条
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                names.forEachIndexed { index, name ->
                    val isCurrent = index == pagerState.currentPage
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (isCurrent) Modifier.border(2.dp, Color.White, RoundedCornerShape(10.dp))
                                else Modifier
                            )
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "查看第 ${index + 1} 张照片",
                            ) { scope.launch { pagerState.animateScrollToPage(index) } }
                            .semantics { selected = isCurrent },
                    ) {
                        StoredPhoto(
                            name = name,
                            description = "缩略图 ${index + 1}",
                            modifier = Modifier.fillMaxSize(),
                            maxSide = 160,
                        )
                    }
                }
            }
        }
    }
}
