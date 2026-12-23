package com.lin0721.linmusic.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.ui.icons.ArrowBack
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.theme.MelodiaColors

// 侧边栏二级页通用脚手架。
// wideLayout 为真时平板上不再限宽，供网格这类需要铺满内容区的页面使用；
// transparentTopBar 为真时内容绘制到顶栏下方，底色按 topBarScrollProgress 从透明过渡到 PageFill
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SecondaryScreenScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    wideLayout: Boolean = false,
    showBack: Boolean = true,
    transparentTopBar: Boolean = false,
    topBarScrollProgress: Float = 0f,
    topBarContentColor: Color? = null,
    topBarBottomContent: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    if (transparentTopBar) {
        val progress = topBarScrollProgress.coerceIn(0f, 1f)
        val effectiveContentColor = if (topBarContentColor != null) {
            lerp(topBarContentColor, MelodiaColors.TextPrimary, progress)
        } else {
            MelodiaColors.TextPrimary
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MelodiaColors.PageFill)
        ) {
            if (wideLayout) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    content = content
                )
            } else {
                AdaptiveContentWidth {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        content = content
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(MelodiaColors.pageFill(progress))
            ) {
                TopAppBar(
                    title = {
                        Text(
                            text = title,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = effectiveContentColor
                        )
                    },
                    navigationIcon = {
                        if (showBack) {
                            MelodiaIconButton(onClick = onBack) {
                                Icon(
                                    imageVector = MelodiaIcons.ArrowBack,
                                    contentDescription = S.common.back,
                                    tint = effectiveContentColor
                                )
                            }
                        }
                    },
                    actions = actions,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
                topBarBottomContent?.invoke(this)
            }
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MelodiaColors.TextPrimary
                    )
                },
                navigationIcon = {
                    if (showBack) {
                        MelodiaIconButton(onClick = onBack) {
                            Icon(
                                imageVector = MelodiaIcons.ArrowBack,
                                contentDescription = S.common.back,
                                tint = MelodiaColors.TextPrimary
                            )
                        }
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MelodiaColors.PageFill)
            )
        },
        containerColor = MelodiaColors.PageFill
    ) { innerPadding ->
        if (wideLayout) {
            Column(
                modifier = Modifier.padding(innerPadding).fillMaxSize(),
                content = content
            )
        } else {
            AdaptiveContentWidth(modifier = Modifier.padding(innerPadding)) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    content = content
                )
            }
        }
    }
}
