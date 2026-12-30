package pl.perkusja

import android.content.Context
import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.media.midi.MidiReceiver
import android.os.Handler
import android.os.Looper

/** Natywne połączenie z perkusją. Znaczniki czasu pochodzą z systemu, więc opóźnienie ekranu nie psuje oceny rytmu. */
class Midi(context: Context, private val onMessage: (Int, Int, Int, Long) -> Unit, private val onDevices: (String) -> Unit) {
    private class Open(val device: MidiDevice, val from: MidiOutputPort, val to: MidiInputPort?, val name: String)

    private val manager = context.getSystemService(Context.MIDI_SERVICE) as? MidiManager
    private val main = Handler(Looper.getMainLooper())
    private val open = HashMap<Int, Open>()
    private val opening = HashSet<Int>()

    private val callback = object : MidiManager.DeviceCallback() {
        override fun onDeviceAdded(info: MidiDeviceInfo) = connect(info)
        override fun onDeviceRemoved(info: MidiDeviceInfo) { close(info.id); report() }
    }

    fun start() {
        val m = manager ?: return onDevices("")
        m.registerDeviceCallback(callback, main)
        m.devices.forEach { connect(it) }
        report()
    }

    fun stop() {
        manager?.unregisterDeviceCallback(callback)
        open.keys.toList().forEach { close(it) }
        opening.clear()
    }

    private fun connect(info: MidiDeviceInfo) {
        if (info.type != MidiDeviceInfo.TYPE_USB || info.outputPortCount == 0) return
        if (open.containsKey(info.id) || !opening.add(info.id)) return
        manager?.openDevice(info, { device ->
            val wanted = opening.remove(info.id)
            if (device != null) {
                val from = if (wanted) device.openOutputPort(0) else null
                if (from == null) device.close()
                else {
                    val parser = MidiParser(onMessage)
                    from.connect(object : MidiReceiver() {
                        override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) =
                            parser.feed(msg, offset, count, if (timestamp > 0) timestamp else System.nanoTime())
                    })
                    val to = if (info.inputPortCount > 0) device.openInputPort(0) else null
                    val p = info.properties
                    val name = p.getString(MidiDeviceInfo.PROPERTY_PRODUCT) ?: p.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "perkusja"
                    synchronized(open) { open[info.id] = Open(device, from, to, name) }
                }
            }
            report()
        }, main)
    }

    private fun close(id: Int) {
        opening.remove(id)
        val o = synchronized(open) { open.remove(id) } ?: return
        try { o.from.close(); o.to?.close(); o.device.close() } catch (e: Exception) { }
    }

    fun send(bytes: ByteArray, timeNs: Long) {
        val ports = synchronized(open) { open.values.mapNotNull { it.to } }
        for (p in ports) try { p.send(bytes, 0, bytes.size, timeNs) } catch (e: Exception) { }
    }

    /** "1|nazwa" gdy można też grać dźwięki modułu, "0|nazwa" gdy tylko odbieramy, "" gdy nic nie ma. */
    fun describe(): String = synchronized(open) { open.values.firstOrNull()?.let { (if (it.to != null) "1|" else "0|") + it.name } ?: "" }
    private fun report() = onDevices(describe())
}
