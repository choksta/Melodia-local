package com.lin0721.linmusic.core.librarystore

import com.lin0721.linmusic.core.auth.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

// 配合 InMemoryPreferencesStore 使用：Unconfined 让账号基线在构造期间同步建立，随后切号必定触发清空
internal fun testLibraryStoreCoordinator(prefs: UserPreferences, storeScope: CoroutineScope) =
    LibraryStoreCoordinator(prefs, CoroutineScope(storeScope.coroutineContext + Dispatchers.Unconfined))
