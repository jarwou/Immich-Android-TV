package nl.giejay.android.tv.immich.shared.prefs

import android.content.Context
import android.content.SharedPreferences
import nl.giejay.android.tv.immich.BuildConfig
import nl.giejay.android.tv.immich.R

private const val SHORT_SHA_LENGTH = 12

internal fun formatBuildIdentity(version: String, code: Int, commit: String): String =
    "$version ($code) · ${commit.take(SHORT_SHA_LENGTH)}"

/** A focusable information row following the existing ActionPref pattern; nothing is persisted. */
data object BuildIdentityPref : ActionPref(
    keyOverride = "build_identity",
    titleRes = R.string.build_identity,
    summaryRes = 0,
    onClick = { _, _ -> false },
) {
    val value: String
        get() = formatBuildIdentity(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.SOURCE_COMMIT)

    override fun getValue(sharedPreferences: SharedPreferences): String = value

    override fun resolveSummary(context: Context): String = value
}
