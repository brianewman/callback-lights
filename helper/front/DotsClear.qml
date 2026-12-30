import QtQuick 2.6
import "Draw.js" as D

// CLEAR? about one message or missed call: whose it is, which key says yes and which no, and a
// countdown bar that runs out while it waits. Then, once it is gone, the sign that it is.
Item {
    id: s
    property string kind: "message"
    property string who
    property string app
    property bool done
    property real rest: 1               // of the time to answer, 1 to 0
    property int theme: 0
    readonly property var lines: D.clearLines(kind, who, app)
    onLinesChanged: board.requestPaint()
    onDoneChanged: board.requestPaint()
    onRestChanged: board.requestPaint()
    onThemeChanged: board.requestPaint()

    Canvas {
        id: board
        anchors.fill: parent
        onPaint: D.clear(getContext("2d"), s.lines, s.done, s.rest)
    }
}
