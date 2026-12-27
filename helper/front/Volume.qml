import QtQuick 2.6
import org.nemomobile.lipstick 0.1

// The volume while music plays on the closed phone. The phone changes it by itself at each press of a volume key,
// for some players, and goes on while the key is held; for others it does not. Here a press counts for exactly
// what it is meant for: one step, more while it is held, or none when the key does something else. So as long
// as a key is down, and a moment after, the volume is put back to where it should be.
// Never past the level from which the phone warns about loud music, until that was accepted on the open phone.
Item {
    id: s
    readonly property int most: control.maximumVolume
    readonly property int now: target >= 0 ? target : control.volume
    property int target: -1             // where it should be while a key counts
    property int before: -1             // where it was when no key was down: the phone may be faster than the key's news
    property int way: 0
    signal moved()

    function press(w) {
        ends.stop()
        if (target < 0) target = before < 0 ? control.volume : before
        way = w
        go()
        more.interval = 500
        if (way) more.restart()
        lost.restart()
    }
    function release() { if (target < 0) return; more.stop(); lost.stop(); way = 0; ends.restart() }
    function go() {
        if (way > 0) target = Math.max(target, Math.min(target + 1, control.restrictedVolume, most))
        else if (way < 0) target = Math.max(0, target - 1)
        keep()
        if (way) moved()
    }
    function keep() { if (target >= 0 && control.volume !== target) control.volume = target }

    VolumeControl { id: control; onVolumeChanged: if (s.target >= 0) s.keep(); else calm.restart() }
    Timer { id: calm; interval: 400; onTriggered: if (s.target < 0) s.before = control.volume }
    Timer { id: more; repeat: true; onTriggered: { interval = 200; s.go() } }
    Timer { id: ends; interval: 400; onTriggered: { s.before = s.target; s.target = -1; calm.restart() } }
    Timer { id: lost; interval: 8000; onTriggered: s.release() }        // the news that the key is up never came
    Component.onCompleted: calm.restart()
}
