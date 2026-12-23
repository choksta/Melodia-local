package com.lin0721.linmusic.core.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

// 防止全展开状态下继续上滑触发底栏物理回弹抽搐
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberSheetUpwardLock(sheetState: SheetState): NestedScrollConnection {
    return remember(sheetState) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                return if (available.y < 0f && sheetState.targetValue == SheetValue.Expanded) {
                    available
                } else {
                    Offset.Zero
                }
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                return if (available.y < 0f && sheetState.targetValue == SheetValue.Expanded) {
                    available
                } else {
                    Velocity.Zero
                }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                return if (available.y < 0f && sheetState.targetValue == SheetValue.Expanded) {
                    available
                } else {
                    Velocity.Zero
                }
            }
        }
    }
}
