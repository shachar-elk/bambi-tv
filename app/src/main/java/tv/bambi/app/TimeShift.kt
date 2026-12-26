package tv.bambi.app

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline

/**
 * Going back in a live broadcast. Nothing is recorded: channels publish the last seconds, minutes or hours of
 * their stream, and that is how far back it is possible to go.
 */
object TimeShift {
    const val STEP_MS = 30_000L
    /** Closer to the live point than this counts as live; the position jitters by a few seconds. */
    const val LIVE_MS = 15_000L
    /** The oldest seconds are about to be removed by the channel, so stay clear of them. */
    private const val EDGE_MS = 10_000L

    /** Where "live" is inside the published stretch. */
    private fun live(p: Player): Long {
        if (p.currentTimeline.isEmpty || !p.isCurrentMediaItemLive) return 0
        val at = p.currentTimeline.getWindow(p.currentMediaItemIndex, Timeline.Window()).defaultPositionMs
        return if (at == C.TIME_UNSET) 0 else at
    }

    /** How far behind the live broadcast the picture is. */
    fun behind(p: Player): Long = if (live(p) == 0L) 0 else (live(p) - p.currentPosition).coerceAtLeast(0)

    /** How far behind it is possible to be. */
    fun reach(p: Player): Long = if (!p.isCurrentMediaItemSeekable) 0 else (live(p) - EDGE_MS).coerceAtLeast(0)

    fun canGoBack(p: Player) = reach(p) >= LIVE_MS

    fun toLive(p: Player) = p.seekToDefaultPosition()

    /** Moves to [behind] ms before live, as far as the channel allows. */
    fun to(p: Player, behind: Long) {
        if (behind < LIVE_MS / 2) toLive(p) else if (canGoBack(p)) p.seekTo(live(p) - minOf(behind, reach(p)))
    }

    /** 1:05 or 1:02:05 */
    fun length(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun describeReach(ms: Long): String {
        val minutes = ms / 60_000
        return when {
            ms < LIVE_MS -> tr("הערוץ הזה לא שומר שידור אחורה. אפשר לעצור רק לזמן קצר.", "This channel keeps nothing to go back to. It can only be paused briefly.", "هذه القناة لا تحفظ البث السابق. يمكن إيقافها لوقت قصير فقط.")
            minutes < 1 -> tr("בערוץ הזה אפשר לחזור עד ${ms / 1000} שניות אחורה.", "On this channel you can go back up to ${ms / 1000} seconds.", "في هذه القناة يمكن الرجوع حتى ${ms / 1000} ثانية.")
            minutes == 1L -> tr("בערוץ הזה אפשר לחזור עד דקה אחורה.", "On this channel you can go back up to a minute.", "في هذه القناة يمكن الرجوع حتى دقيقة واحدة.")
            minutes < 90 -> tr("בערוץ הזה אפשר לחזור עד $minutes דקות אחורה.", "On this channel you can go back up to $minutes minutes.", "في هذه القناة يمكن الرجوع حتى $minutes دقيقة.")
            else -> tr("בערוץ הזה אפשר לחזור עד ${minutes / 60} שעות${if (minutes % 60 > 0) " ו־${minutes % 60} דקות" else ""} אחורה.",
                "On this channel you can go back up to ${minutes / 60} hours${if (minutes % 60 > 0) " and ${minutes % 60} minutes" else ""}.", "في هذه القناة يمكن الرجوع حتى ${minutes / 60}:${"%02d".format(minutes % 60)} ساعة.")
        }.replace("עד 1 שעות", "עד שעה").replace("to 1 hours", "to an hour")
    }
}
