package pl.perkusja

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64

/**
 * Nagrywa wbudowanym mikrofonem telefonu. Nie zmienia trybu dźwięku i nie otwiera kanału rozmowy Bluetooth,
 * dlatego słuchawki bezprzewodowe zostają w trybie muzyki.
 */
class Recorder(context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val rate = 48000
    @Volatile private var running = false
    private var thread: Thread? = null
    private val chunk = 480000 // 5 s dźwięku; odebrane porcje są zwalniane, więc długi utwór nie zapełnia pamięci
    private val chunks = ArrayList<ByteArray?>()
    @Volatile private var filled = 0
    /** Chwila pierwszej próbki według System.nanoTime, w ms. */
    @Volatile var startMs = 0.0; private set

    fun start(seconds: Int): Boolean {
        stop()
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        // VOICE_RECOGNITION: bez wyciszania echa i szumów, które wycięłyby muzykę
        val rec = try { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, rate / 2)) }
            catch (e: Exception) { return false }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        for (d in audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) if (d.type == AudioDeviceInfo.TYPE_BUILTIN_MIC) { rec.setPreferredDevice(d); break }
        val limit = rate * 2 * seconds
        clear(); startMs = 0.0; running = true
        val t = Thread {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                rec.startRecording()
                var first = Double.MAX_VALUE
                while (running && filled < limit) {
                    val at = filled % chunk
                    if (at == 0) synchronized(chunks) { chunks.add(ByteArray(chunk)) }
                    val buffer = synchronized(chunks) { chunks[filled / chunk] } ?: break
                    val n = rec.read(buffer, at, minOf(960, chunk - at))
                    if (n <= 0) break
                    filled += n
                    first = minOf(first, System.nanoTime() / 1e6 - filled / 2 * 1000.0 / rate) // najszybszy odczyt jest najbliżej prawdy
                    startMs = first
                }
            } catch (e: Exception) { } finally { try { rec.stop() } catch (e: Exception) { }; rec.release(); running = false }
        }
        thread = t
        t.start()
        return true
    }

    fun stop() { running = false; try { thread?.join(600) } catch (e: InterruptedException) { }; thread = null }
    fun seconds(): Double = filled / 2.0 / rate
    /** Pełna porcja albo, po zatrzymaniu, niepełna ostatnia. Pusty napis: jeszcze nie ma. */
    fun part(index: Int): String {
        val size = minOf(chunk, filled - index * chunk)
        if (size <= 0 || (size < chunk && running)) return ""
        val bytes = synchronized(chunks) { val b = chunks.getOrNull(index); if (b != null && size == chunk) chunks[index] = null; b } ?: return ""
        return Base64.encodeToString(bytes, 0, size, Base64.NO_WRAP)
    }
    fun clear() { synchronized(chunks) { chunks.clear() }; filled = 0 }

    /** Stan dźwięku do raportu: tryb 0 = muzyka, 3 = rozmowa (to on przygłusza słuchawki). */
    @Suppress("DEPRECATION")
    fun state(): String = "tryb=" + audio.mode + " sco=" + audio.isBluetoothScoOn + " wyjscia=" + audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).joinToString("/") { it.type.toString() }
    fun wireless(): Boolean = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == 26 || it.type == 27 }
}
