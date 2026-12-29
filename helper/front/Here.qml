import QtQuick 2.6
import QtPositioning 5.4

// Where the phone is, asked once: by the networks around, which takes some ten seconds. It is only there while it
// asks (see Main.qml), so nothing of this stays on. With Location off in the phone's settings no answer comes.
Item {
    signal found(real latitude, real longitude)
    PositionSource {
        id: source
        active: false
        preferredPositioningMethods: PositionSource.NonSatellitePositioningMethods
        onPositionChanged: { var c = position.coordinate; if (c.isValid && Date.now() - position.timestamp < 600000) found(c.latitude, c.longitude) }
        Component.onCompleted: update()
    }
}
