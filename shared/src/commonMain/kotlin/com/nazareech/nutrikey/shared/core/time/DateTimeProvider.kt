package com.nazareech.nutrikey.shared.core.time

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

interface DateTimeProvider {
    fun nowEpochMs(): Long
    fun todayLocalDate(): LocalDate
    fun todayIsoDate(): String = todayLocalDate().toString()
    fun currentTimeZone(): TimeZone = TimeZone.currentSystemDefault()
}

class SystemDateTimeProvider(
    private val timeZoneProvider: () -> TimeZone = { TimeZone.currentSystemDefault() },
) : DateTimeProvider {
    override fun nowEpochMs(): Long = Clock.System.now().toEpochMilliseconds()

    override fun todayLocalDate(): LocalDate =
        Clock.System.now().toLocalDateTime(timeZoneProvider()).date

    override fun currentTimeZone(): TimeZone = timeZoneProvider()
}

fun interface IdGenerator {
    fun nextId(): String
}

@OptIn(ExperimentalUuidApi::class)
class UuidIdGenerator : IdGenerator {
    override fun nextId(): String = Uuid.random().toString()
}
