package com.bubble.water

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import kotlin.math.max

/**
 * HxCore 音频引擎能力探测。
 *
 * 部分定制 ROM 会在 `new Equalizer(...)` 时直接抛
 * 「Cannot initialize effect engine, Error -3」。如果等到真正播放时才挂音效，
 * 播放器会整条链初始化失败（表现为所有歌都放不出来）。
 *
 * 这里用一条只存在几十毫秒的 AudioTrack 建一个临时会话，提前把
 * 均衡器 / 响度增强器都试建一次：能建起来就返回真实频段表，
 * Dart 侧据此决定要不要把音效挂到播放器上；建不起来就只保留 UI。
 */
object SfxProbe {

    fun probe(): Map<String, Any> {
        val out = HashMap<String, Any>()
        out["ok"] = false
        var track: AudioTrack? = null
        var eq: Equalizer? = null
        var le: LoudnessEnhancer? = null
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                44100,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(44100)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(max(minBuf, 8192))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            // 会话要在「已开始」状态下部分机型才允许挂效果器
            runCatching { track.play() }
            Thread.sleep(20)

            val session = track.audioSessionId
            if (session == 0) {
                out["error"] = "audio session unavailable"
                return out
            }

            eq = Equalizer(0, session)
            val bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange // milliBel
            val freqs = ArrayList<Int>(bands)
            for (i in 0 until bands) {
                freqs.add(eq.getCenterFreq(i.toShort()) / 1000)
            }
            out["bands"] = bands
            out["minDb"] = range[0] / 100.0
            out["maxDb"] = range[1] / 100.0
            out["freqs"] = freqs

            le = LoudnessEnhancer(session)
            le.setTargetGain(0)
            out["loudness"] = true
            out["ok"] = true
        } catch (t: Throwable) {
            out["ok"] = false
            out["error"] = t.message ?: t.javaClass.simpleName
        } finally {
            runCatching { eq?.release() }
            runCatching { le?.release() }
            runCatching { track?.stop() }
            runCatching { track?.release() }
        }
        return out
    }
}
