package com.kyant.backdrop.catalog.utils

/** Android implementation of the catalog's await-frame helper (from kotlinx-coroutines-android). */
suspend fun awaitFrame() {
    kotlinx.coroutines.android.awaitFrame()
}
