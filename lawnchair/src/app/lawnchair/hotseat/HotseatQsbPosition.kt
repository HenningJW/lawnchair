package app.lawnchair.hotseat

import androidx.annotation.StringRes
import com.android.launcher3.R

enum class HotseatQsbPosition(
    val key: String,
    @StringRes val nameResourceId: Int,
) {
    BELOW_ICONS("below_icons", R.string.hotseat_qsb_position_below_icons),
    ABOVE_ICONS("above_icons", R.string.hotseat_qsb_position_above_icons),
    TOP_OF_SCREEN("top_of_screen", R.string.hotseat_qsb_position_top_of_screen),
    ;

    companion object {
        fun fromString(value: String): HotseatQsbPosition = entries.firstOrNull { it.key == value } ?: BELOW_ICONS
    }
}
