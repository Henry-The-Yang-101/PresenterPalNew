package com.presenterpal.app.settings

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.sql.Types

/** Host JVM SQLite driver for androidHostTest where BundledSQLiteDriver's Android JNI binary isn't present. */
internal actual fun createTestSqliteDriver(): SQLiteDriver = object : SQLiteDriver {
    override fun open(fileName: String): SQLiteConnection =
        JdbcSqliteConnection(DriverManager.getConnection("jdbc:sqlite:$fileName"))
}

private class JdbcSqliteConnection(private val jdbc: Connection) : SQLiteConnection {
    private var inTx = false

    override fun prepare(sql: String): SQLiteStatement {
        val trimmed = sql.trim().uppercase()
        if (trimmed.startsWith("BEGIN")) inTx = true
        else if (trimmed.startsWith("COMMIT") || trimmed.startsWith("ROLLBACK")) inTx = false
        return JdbcSqliteStatement(jdbc.prepareStatement(sql))
    }

    override fun inTransaction(): Boolean = inTx

    override fun close() = jdbc.close()
}

private class JdbcSqliteStatement(private val ps: PreparedStatement) : SQLiteStatement {
    private var executed = false
    private var resultSet: ResultSet? = null

    private fun rs(): ResultSet = checkNotNull(resultSet) { "No active row" }

    override fun bindBlob(index: Int, value: ByteArray) = ps.setBytes(index, value)
    override fun bindDouble(index: Int, value: Double) = ps.setDouble(index, value)
    override fun bindLong(index: Int, value: Long) = ps.setLong(index, value)
    override fun bindText(index: Int, value: String) = ps.setString(index, value)
    override fun bindNull(index: Int) = ps.setNull(index, Types.NULL)

    override fun getBlob(index: Int): ByteArray = rs().getBytes(index + 1)
    override fun getDouble(index: Int): Double = rs().getDouble(index + 1)
    override fun getLong(index: Int): Long = rs().getLong(index + 1)
    override fun getText(index: Int): String = rs().getString(index + 1).orEmpty()
    override fun isNull(index: Int): Boolean = rs().getObject(index + 1) == null

    override fun getColumnCount(): Int = resultSet?.metaData?.columnCount ?: ps.metaData?.columnCount ?: 0
    override fun getColumnName(index: Int): String = rs().metaData.getColumnName(index + 1)
    override fun getColumnType(index: Int): Int = when (rs().getObject(index + 1)) {
        null -> 5
        is Int, is Long -> 1
        is Float, is Double -> 2
        is ByteArray -> 4
        else -> 3
    }

    override fun step(): Boolean {
        if (!executed) {
            executed = true
            val hasResults = ps.execute()
            resultSet = if (hasResults) ps.resultSet else null
            return resultSet?.next() == true
        }
        return resultSet?.next() == true
    }

    override fun reset() {
        resultSet?.close()
        resultSet = null
        executed = false
    }

    override fun clearBindings() = ps.clearParameters()

    override fun close() {
        resultSet?.close()
        ps.close()
    }
}
