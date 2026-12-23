package app.dualdeck.hanjm.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import com.google.gson.Gson

internal data class HanimeKeyframe(
    val positionMs: Long,
    val prompt: String = ""
)

internal const val MAX_HANIME_LOCAL_KEYFRAMES = 500
internal const val MAX_HANIME_KEYFRAME_PROMPT_LENGTH = 500

internal fun normalizeHanimeKeyframes(keyframes: Iterable<HanimeKeyframe>): List<HanimeKeyframe> =
    keyframes.asSequence()
        .filter { it.positionMs >= 0L }
        .map { it.copy(prompt = it.prompt.take(MAX_HANIME_KEYFRAME_PROMPT_LENGTH)) }
        .distinctBy(HanimeKeyframe::positionMs)
        .sortedBy(HanimeKeyframe::positionMs)
        .take(MAX_HANIME_LOCAL_KEYFRAMES)
        .toList()

internal fun upsertHanimeKeyframe(
    keyframes: List<HanimeKeyframe>,
    previousPositionMs: Long?,
    replacement: HanimeKeyframe
): List<HanimeKeyframe> = normalizeHanimeKeyframes(
    keyframes.filterNot {
        it.positionMs == previousPositionMs || it.positionMs == replacement.positionMs
    } + replacement
)

internal fun removeHanimeKeyframe(
    keyframes: List<HanimeKeyframe>,
    positionMs: Long
): List<HanimeKeyframe> = keyframes.filterNot { it.positionMs == positionMs }

internal class HanimeKeyframeStore(
    private val preferences: SharedPreferences,
    private val gson: Gson = Gson()
) {
    constructor(context: Context) : this(
        context.getSharedPreferences("hanime_local_keyframes", Context.MODE_PRIVATE)
    )

    fun read(videoCode: String): List<HanimeKeyframe> {
        val raw = preferences.getString(preferenceKey(videoCode), null) ?: return emptyList()
        val parsed = runCatching {
            gson.fromJson(raw, Array<HanimeKeyframe>::class.java)?.asList().orEmpty()
        }.getOrDefault(emptyList())
        return normalizeHanimeKeyframes(parsed)
    }

    fun write(videoCode: String, keyframes: Iterable<HanimeKeyframe>) {
        val normalized = normalizeHanimeKeyframes(keyframes)
        preferences.edit()
            .putString(preferenceKey(videoCode), gson.toJson(normalized))
            .apply()
    }

    private fun preferenceKey(videoCode: String): String {
        val encoded = Base64.encodeToString(
            videoCode.toByteArray(Charsets.UTF_8),
            Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING
        )
        return "video:$encoded"
    }
}
