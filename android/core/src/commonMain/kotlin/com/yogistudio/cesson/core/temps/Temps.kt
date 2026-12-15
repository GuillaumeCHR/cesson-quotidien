package com.yogistudio.cesson.core.temps

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.offsetAt
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/*
 * Le temps en code commun (Android, iOS, desktop). L'app a été écrite avec java.time, absent d'iOS : ces fonctions
 * donnent aux types de kotlinx-datetime et de kotlin.time les noms de java.time dont le code se sert, avec le même
 * comportement, pour que le portage ne change ni les calculs ni l'affichage. Les cas couverts sont ceux de l'app,
 * pas toute l'API de java.time. Les tests (TempsTest) les comparent à java.time.
 */

/** Le seul fuseau de l'app : Cesson-Sévigné. */
val FuseauParis: TimeZone = TimeZone.of("Europe/Paris")

// ---- Instant -------------------------------------------------------------------------------------------------

fun Instant.Companion.ofEpochSecond(secondes: Long): Instant = fromEpochSeconds(secondes)
fun Instant.Companion.ofEpochMilli(ms: Long): Instant = fromEpochMilliseconds(ms)
val Instant.Companion.EPOCH: Instant get() = fromEpochSeconds(0)

fun Instant.plusSeconds(secondes: Long): Instant = this + secondes.seconds
fun Instant.minusSeconds(secondes: Long): Instant = this - secondes.seconds
fun Instant.plusMillis(ms: Long): Instant = this + ms.milliseconds
fun Instant.isAfter(autre: Instant): Boolean = this > autre
fun Instant.isBefore(autre: Instant): Boolean = this < autre
fun Instant.toEpochMilli(): Long = toEpochMilliseconds()
val Instant.epochSecond: Long get() = epochSeconds
fun Instant.atZone(zone: TimeZone): ZonedDateTime = ZonedDateTime.ofInstant(this, zone)

// ---- Durées --------------------------------------------------------------------------------------------------

fun Duration.Companion.between(debut: Instant, fin: Instant): Duration = fin - debut
fun Duration.Companion.between(debut: ZonedDateTime, fin: ZonedDateTime): Duration = fin.toInstant() - debut.toInstant()
fun Duration.Companion.ofDays(n: Long): Duration = n.days
fun Duration.Companion.ofHours(n: Long): Duration = n.hours
fun Duration.Companion.ofMinutes(n: Long): Duration = n.minutes
fun Duration.Companion.ofSeconds(n: Long): Duration = n.seconds
fun Duration.Companion.ofMillis(n: Long): Duration = n.milliseconds

fun Duration.toDays(): Long = inWholeDays
fun Duration.toHours(): Long = inWholeHours
fun Duration.toMinutes(): Long = inWholeMinutes
fun Duration.toSeconds(): Long = inWholeSeconds
fun Duration.toMillis(): Long = inWholeMilliseconds
fun Duration.toMinutesPart(): Int = (inWholeMinutes % 60).toInt()
fun Duration.plusSeconds(n: Long): Duration = this + n.seconds
fun Duration.minusSeconds(n: Long): Duration = this - n.seconds
/** Secondes entières, arrondies vers le bas comme Duration.getSeconds de java.time (y compris pour une durée négative). */
val Duration.seconds: Long get() = inWholeNanoseconds.floorDiv(1_000_000_000L)

// ---- Dates ---------------------------------------------------------------------------------------------------

fun LocalDate.Companion.of(annee: Int, mois: Int, jour: Int): LocalDate = LocalDate(annee, mois, jour)
fun LocalDate.Companion.of(annee: Int, mois: Month, jour: Int): LocalDate = LocalDate(annee, mois, jour)
fun LocalDate.Companion.now(zone: TimeZone = FuseauParis): LocalDate = Clock.System.todayIn(zone)
fun LocalDate.Companion.ofEpochDay(jour: Long): LocalDate = fromEpochDays(jour)

fun LocalDate.plusDays(n: Long): LocalDate = plus(n, DateTimeUnit.DAY)
fun LocalDate.plusDays(n: Int): LocalDate = plus(n, DateTimeUnit.DAY)
fun LocalDate.minusDays(n: Long): LocalDate = minus(n, DateTimeUnit.DAY)
fun LocalDate.minusDays(n: Int): LocalDate = minus(n, DateTimeUnit.DAY)
fun LocalDate.plusWeeks(n: Long): LocalDate = plus(n * 7, DateTimeUnit.DAY)
fun LocalDate.plusWeeks(n: Int): LocalDate = plus(n * 7, DateTimeUnit.DAY)
fun LocalDate.plusMonths(n: Long): LocalDate = plus(n, DateTimeUnit.MONTH)
fun LocalDate.plusMonths(n: Int): LocalDate = plus(n, DateTimeUnit.MONTH)
fun LocalDate.isAfter(autre: LocalDate): Boolean = this > autre
fun LocalDate.isBefore(autre: LocalDate): Boolean = this < autre
fun LocalDate.isEqual(autre: LocalDate): Boolean = this == autre
val LocalDate.dayOfMonth: Int get() = day
val LocalDate.monthValue: Int get() = month.number
fun LocalDate.withDayOfMonth(jour: Int): LocalDate = LocalDate(year, month, jour)
fun LocalDate.lengthOfMonth(): Int = LocalDate(year, month, 1).plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY).day
fun LocalDate.toEpochDay(): Long = toEpochDays()
fun LocalDate.atStartOfDay(zone: TimeZone): ZonedDateTime = ZonedDateTime.ofInstant(atStartOfDayIn(zone), zone)
fun LocalDate.atStartOfDay(): LocalDateTime = LocalDateTime(this, LocalTime(0, 0))
fun LocalDate.atTime(heure: Int, minute: Int): LocalDateTime = LocalDateTime(this, LocalTime(heure, minute))
fun LocalDate.atTime(heure: LocalTime): LocalDateTime = LocalDateTime(this, heure)

/** Nombre de jours de [debut] à [fin] (négatif si [fin] précède [debut]) : ChronoUnit.DAYS.between de java.time. */
fun joursEntre(debut: LocalDate, fin: LocalDate): Long = debut.daysUntil(fin).toLong()

/** Premier [jour] de la semaine à partir de [date] en reculant, [date] comprise : TemporalAdjusters.previousOrSame. */
fun LocalDate.precedentOuMeme(jour: DayOfWeek): LocalDate =
    minusDays(((dayOfWeek.isoDayNumber - jour.isoDayNumber) + 7) % 7)

/** [rang]-ième [jour] du mois de [date] (rang ≥ 1) : TemporalAdjusters.dayOfWeekInMonth. */
fun LocalDate.nemeJourDuMois(rang: Int, jour: DayOfWeek): LocalDate {
    val premier = withDayOfMonth(1)
    val decalage = ((jour.isoDayNumber - premier.dayOfWeek.isoDayNumber) + 7) % 7
    return premier.plusDays(decalage + 7 * (rang - 1))
}

/** Numéro de la semaine ISO 8601 (IsoFields.WEEK_OF_WEEK_BASED_YEAR) : celle qui contient le jeudi. */
fun LocalDate.semaineIso(): Int = (plusDays(4 - dayOfWeek.isoDayNumber).dayOfYear - 1) / 7 + 1

val DayOfWeek.value: Int get() = isoDayNumber
val Month.value: Int get() = number

// ---- Heures --------------------------------------------------------------------------------------------------

fun LocalTime.Companion.of(heure: Int, minute: Int, seconde: Int = 0): LocalTime = LocalTime(heure, minute, seconde)
fun LocalTime.Companion.now(zone: TimeZone = FuseauParis): LocalTime = Clock.System.now().toLocalDateTime(zone).time
fun LocalTime.atDate(date: LocalDate): LocalDateTime = LocalDateTime(date, this)
fun LocalTime.isAfter(autre: LocalTime): Boolean = this > autre
fun LocalTime.isBefore(autre: LocalTime): Boolean = this < autre
fun LocalTime.plusMinutes(n: Long): LocalTime = LocalTime.fromSecondOfDay(((toSecondOfDay() + n * 60) % 86400 + 86400).toInt() % 86400)

fun LocalDateTime.Companion.of(annee: Int, mois: Int, jour: Int, heure: Int, minute: Int): LocalDateTime = LocalDateTime(annee, mois, jour, heure, minute)
fun LocalDateTime.Companion.now(zone: TimeZone = FuseauParis): LocalDateTime = Clock.System.now().toLocalDateTime(zone)
fun LocalDateTime.atZone(zone: TimeZone): ZonedDateTime = ZonedDateTime.of(this, zone)
fun LocalDateTime.toLocalDate(): LocalDate = date
fun LocalDateTime.toLocalTime(): LocalTime = time
val LocalDateTime.dayOfMonth: Int get() = day
fun LocalDateTime.plusDays(n: Long): LocalDateTime = LocalDateTime(date.plusDays(n), time)
fun LocalDateTime.plusDays(n: Int): LocalDateTime = plusDays(n.toLong())
fun LocalDateTime.isAfter(autre: LocalDateTime): Boolean = this > autre
fun LocalDateTime.isBefore(autre: LocalDateTime): Boolean = this < autre

// ---- Date et heure dans un fuseau ------------------------------------------------------------------------------

/**
 * Un instant vu à Cesson (ou dans un autre fuseau) : l'équivalent du ZonedDateTime de java.time, réduit à ce dont
 * l'app se sert. Les unités de date (jours) s'ajoutent sur la date locale, les unités de temps sur l'instant,
 * comme dans java.time.
 */
class ZonedDateTime private constructor(private val instant: Instant, val zone: TimeZone) : Comparable<ZonedDateTime> {
    private val local: LocalDateTime = instant.toLocalDateTime(zone)

    fun toInstant(): Instant = instant
    fun toLocalDate(): LocalDate = local.date
    fun toLocalTime(): LocalTime = local.time
    fun toLocalDateTime(): LocalDateTime = local
    val year: Int get() = local.year
    val month: Month get() = local.month
    val monthValue: Int get() = local.month.number
    val dayOfMonth: Int get() = local.day
    val dayOfWeek: DayOfWeek get() = local.dayOfWeek
    val dayOfYear: Int get() = local.dayOfYear
    val hour: Int get() = local.hour
    val minute: Int get() = local.minute
    val second: Int get() = local.second

    fun plusDays(n: Long): ZonedDateTime = of(LocalDateTime(local.date.plusDays(n), local.time), zone)
    fun minusDays(n: Long): ZonedDateTime = plusDays(-n)
    fun plusHours(n: Long): ZonedDateTime = ofInstant(instant + n.hours, zone)
    fun minusHours(n: Long): ZonedDateTime = plusHours(-n)
    fun plusMinutes(n: Long): ZonedDateTime = ofInstant(instant + n.minutes, zone)
    fun minusMinutes(n: Long): ZonedDateTime = plusMinutes(-n)
    fun plusSeconds(n: Long): ZonedDateTime = ofInstant(instant + n.seconds, zone)
    fun minusSeconds(n: Long): ZonedDateTime = plusSeconds(-n)
    fun withHour(h: Int): ZonedDateTime = of(LocalDateTime(local.date, LocalTime(h, local.minute, local.second, local.nanosecond)), zone)
    fun withMinute(m: Int): ZonedDateTime = of(LocalDateTime(local.date, LocalTime(local.hour, m, local.second, local.nanosecond)), zone)
    fun withSecond(s: Int): ZonedDateTime = of(LocalDateTime(local.date, LocalTime(local.hour, local.minute, s, local.nanosecond)), zone)
    fun withNano(n: Int): ZonedDateTime = of(LocalDateTime(local.date, LocalTime(local.hour, local.minute, local.second, n)), zone)
    fun isAfter(autre: ZonedDateTime): Boolean = instant > autre.instant
    fun isBefore(autre: ZonedDateTime): Boolean = instant < autre.instant

    override fun compareTo(other: ZonedDateTime): Int = instant.compareTo(other.instant)
    override fun equals(other: Any?): Boolean = other is ZonedDateTime && other.instant == instant && other.zone == zone
    override fun hashCode(): Int = instant.hashCode() * 31 + zone.hashCode()
    override fun toString(): String = "$local[$zone]"

    companion object {
        fun ofInstant(instant: Instant, zone: TimeZone): ZonedDateTime = ZonedDateTime(instant, zone)
        fun of(local: LocalDateTime, zone: TimeZone): ZonedDateTime = ZonedDateTime(local.toInstant(zone), zone)
        fun of(date: LocalDate, heure: LocalTime, zone: TimeZone): ZonedDateTime = of(LocalDateTime(date, heure), zone)
        fun of(annee: Int, mois: Int, jour: Int, heure: Int, minute: Int, seconde: Int, nano: Int, zone: TimeZone): ZonedDateTime =
            of(LocalDateTime(annee, mois, jour, heure, minute, seconde, nano), zone)
        fun now(zone: TimeZone = FuseauParis): ZonedDateTime = ZonedDateTime(Clock.System.now(), zone)
    }
}

// ---- Changements d'heure ---------------------------------------------------------------------------------------

/**
 * Premier changement d'heure après [debut] et avant [limite] : son instant et le décalage en heures (+1 au passage à
 * l'heure d'été, −1 à l'heure d'hiver). Comme ZoneRules.nextTransition, que kotlinx-datetime n'expose pas ; la
 * fenêtre doit être courte (quelques jours) pour ne contenir qu'un changement.
 */
fun TimeZone.prochainChangementHeure(debut: Instant, limite: Instant): Pair<Instant, Int>? {
    val avant = offsetAt(debut)
    if (offsetAt(limite) == avant) return null
    var a = debut
    var b = limite
    while (b - a > 1.seconds) {
        val milieu = Instant.fromEpochSeconds(a.epochSeconds + (b.epochSeconds - a.epochSeconds) / 2)
        if (offsetAt(milieu) == avant) a = milieu else b = milieu
    }
    return b to (offsetAt(b).totalSeconds - avant.totalSeconds) / 3600
}

// ---- Jour et mois sans année -----------------------------------------------------------------------------------

/** Jour de l'année sans année (jours fériés fixes) : le MonthDay de java.time. */
data class MonthDay(val monthValue: Int, val dayOfMonth: Int) {
    companion object {
        fun of(mois: Int, jour: Int): MonthDay = MonthDay(mois, jour)
        fun from(date: LocalDate): MonthDay = MonthDay(date.month.number, date.day)
    }
}
