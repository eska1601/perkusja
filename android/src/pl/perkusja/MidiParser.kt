package pl.perkusja

/** Dzieli strumień bajtów MIDI na pełne komunikaty; jedna paczka z USB może zawierać kilka uderzeń. */
class MidiParser(private val emit: (Int, Int, Int, Long) -> Unit) {
    private var status = 0
    private var first = -1

    fun feed(data: ByteArray, offset: Int, count: Int, timeNs: Long) {
        for (i in offset until offset + count) {
            val b = data[i].toInt() and 0xFF
            when {
                b >= 0xF8 -> { }                                   // zegar i inne komunikaty czasu rzeczywistego
                b >= 0x80 -> { status = if (b < 0xF0) b else 0; first = -1 }
                status == 0 -> { }                                 // wnętrze SysEx
                (status and 0xE0) == 0xC0 -> emit(status, b, 0, timeNs) // program change, aftertouch: jeden bajt
                first < 0 -> first = b
                else -> { emit(status, first, b, timeNs); first = -1 }
            }
        }
    }
}
