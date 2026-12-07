package com.kkubunge.planlog.util

import androidx.compose.ui.graphics.Color
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

object TripDateUtils {

    private val isoFormat: SimpleDateFormat
        get() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }

    private val shortKoreanFormat: SimpleDateFormat
        get() = SimpleDateFormat("M/d(E)", Locale.KOREA)

    private val fullKoreanFormat: SimpleDateFormat
        get() = SimpleDateFormat("yyyy.MM.dd (E)", Locale.KOREA)

    fun todayIso(): String = isoFormat.format(Calendar.getInstance().time)

    fun parseCalendar(isoDate: String): Calendar? {
        return runCatching {
            val parsed = isoFormat.parse(isoDate.trim()) ?: return null
            Calendar.getInstance().apply {
                time = parsed
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
        }.getOrNull()
    }

    fun addDays(isoDate: String, offsetDays: Int): String {
        val cal = parseCalendar(isoDate) ?: return isoDate
        cal.add(Calendar.DAY_OF_MONTH, offsetDays)
        return isoFormat.format(cal.time)
    }

    fun formatDayLabel(startDate: String, dayNumber: Int): String {
        val cal = parseCalendar(startDate) ?: return "Day $dayNumber"
        cal.add(Calendar.DAY_OF_MONTH, (dayNumber - 1).coerceAtLeast(0))
        return "Day $dayNumber · ${shortKoreanFormat.format(cal.time)}"
    }

    fun formatTripPeriod(startDate: String, dayCount: Int): String {
        val safeDays = dayCount.coerceAtLeast(1)
        val startCal = parseCalendar(startDate) ?: return "${safeDays}일 일정"
        val endCal = (startCal.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, safeDays - 1)
        }
        val nights = safeDays - 1
        val nightsLabel = if (nights <= 0) "당일치기" else "${nights}박 ${safeDays}일"
        return "${shortKoreanFormat.format(startCal.time)} ~ ${shortKoreanFormat.format(endCal.time)} ($nightsLabel)"
    }

    fun formatFullDate(isoDate: String): String {
        val cal = parseCalendar(isoDate) ?: return isoDate
        return fullKoreanFormat.format(cal.time)
    }

    fun formatDDay(startDate: String, dayCount: Int, nowMillis: Long = System.currentTimeMillis()): String {
        val startCal = parseCalendar(startDate) ?: return "일정"
        val todayCal = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((startCal.timeInMillis - todayCal.timeInMillis) / 86_400_000L).toInt()
        val safeDays = dayCount.coerceAtLeast(1)
        return when {
            diffDays > 0 -> "D-$diffDays"
            diffDays == 0 -> "오늘 출발"
            diffDays > -safeDays -> "여행 ${-diffDays + 1}일차"
            else -> "다녀온 여행"
        }
    }

    fun formatWon(amount: Long): String {
        if (amount <= 0L) return "0원"
        return "${NumberFormat.getNumberInstance(Locale.KOREA).format(amount)}원"
    }

    fun formatCompactWon(amount: Long): String {
        if (amount <= 0L) return "0원"
        if (amount >= 100_000L && amount % 10_000L == 0L) {
            return "${amount / 10_000L}만원"
        }
        return formatWon(amount)
    }

    fun formatDuration(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        val hours = m / 60
        val rem = m % 60
        return when {
            hours > 0 && rem > 0 -> "${hours}시간 ${rem}분"
            hours > 0 -> "${hours}시간"
            else -> "${m}분"
        }
    }

    private val dayPalette = listOf(
        Color(0xFFE76F51), // Day 1 코랄
        Color(0xFF1D6FA5), // Day 2 오션 블루
        Color(0xFF2A9D8F), // Day 3 에메랄드
        Color(0xFFE9963A), // Day 4 앰버
        Color(0xFF7B5EA7), // Day 5 바이올렛
        Color(0xFFD64576), // Day 6 로즈
    )

    fun dayColor(dayNumber: Int): Color {
        val idx = ((dayNumber - 1).coerceAtLeast(0)) % dayPalette.size
        return dayPalette[idx]
    }
}
