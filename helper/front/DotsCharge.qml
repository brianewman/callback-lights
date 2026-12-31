import QtQuick 2.6
import "Draw.js" as D

// Charging: a lightning bolt of dots fills from the bottom, light runs up through it.
Item {
    id: s
    property date time
    property int level
    property bool lit
    property real t
    property int theme: 0
    readonly property bool full: level >= 100
    readonly property bool moving: !full
    onTimeChanged: board.requestPaint()
    onLevelChanged: board.requestPaint()
    onTChanged: board.requestPaint()
    onThemeChanged: board.requestPaint()

    Canvas {
        id: board
        anchors.fill: parent
        onPaint: D.charge(getContext("2d"), s.time, s.level, s.t)
    }
}
