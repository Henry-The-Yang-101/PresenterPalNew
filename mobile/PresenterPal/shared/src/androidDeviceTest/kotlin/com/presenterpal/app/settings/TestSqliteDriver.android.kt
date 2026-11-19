package com.presenterpal.app.settings

import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

internal actual fun createTestSqliteDriver(): SQLiteDriver = BundledSQLiteDriver()
