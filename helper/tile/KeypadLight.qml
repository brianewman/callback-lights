// Lights: the light behind the keys, for the phone's top menu (added there in Settings, Top menu). First when they
// are lit, as in the phone's own Backlight there: Off, On, Automatic (only where it is dark). Below that how bright,
// the same choice as Keypad light under Tweaks in the app. Runs inside the home screen: nothing in it that waits.
import QtQuick 2.6
import Sailfish.Silica 1.0
import Nemo.Configuration 1.0
import org.nemomobile.systemsettings 1.0
import com.jolla.settings 1.0

SettingsToggle {
    id: root

    readonly property var levels: ["2", "5", "10", "25", "50", "full"]
    // The helper says what is chosen; "no": this version of Sailfish OS lets the keys only be off or full
    readonly property bool dims: level.value !== "no"
    readonly property string current: phone.populated && !phone.backlightEnabled ? "off" : levels.indexOf(level.value) >= 0 ? level.value : "full"
    readonly property string mode: current === "off" ? "off" : phone.backlightAutoBrightnessEnabled && display.ambientLightSensorEnabled ? "auto" : "on"
    onCurrentChanged: if (phone.populated && current !== "off" && level.value === current) last.value = current

    // In the language chosen in the app. A new language: one more line
    readonly property var languages: ({
        en: { off: "Off", on: "On", auto: "Automatic", full: "Full", keys: "Keys ", short: "Auto " },
        cs: { off: "Vypnuto", on: "Zapnuto", auto: "Automaticky", full: "Naplno", keys: "Klávesy ", short: "Auto " }
    })
    readonly property var said: languages[language.value] || languages.en
    function words(o) { return said[o] || o + " %" }
    // The helper hears of it at once. It empties the file as it takes it.
    function choose(o) {
        var x = new XMLHttpRequest()
        x.open("PUT", "file:///run/callback-lights-tile/keypad")
        x.send(o)
    }
    function setMode(o) {
        if (o === "off") { choose("off"); return }
        phone.backlightAutoBrightnessEnabled = o === "auto"
        if (o === "auto") display.ambientLightSensorEnabled = true
        if (mode !== "off") return
        choose(levels.indexOf(last.value) >= 0 ? last.value : "full")       // as bright as they were
    }

    checked: mode !== "off"
    showOnOffLabel: false
    name: (mode === "auto" ? said.short : said.keys) + words(current).toLowerCase()
    icon.source: "image://theme/icon-m-dialpad"
    onToggled: { openMenu(); if (_menuItem) _menuItem._setHighlightedItem(_menuItem.start()) }

    // It stays open until Back, or a touch beside it: what is chosen shows in place, and how bright comes in below.
    menu: Component {
        ContextMenu {
            id: sheet
            closeOnActivation: false
            property bool grown             // open once; from then on its rows move by themselves, and it follows at once
            enabled: _expanded || grown && active
            _openAnimationDuration: grown && active ? 0 : 200
            // The phone writes Cancel on the left key for any menu that has the keys. Nothing is cancelled here, so
            // this holds them instead and says Back; up and down go on to the menu.
            Item {
                id: hold
                SoftKeys.left: SoftKeyAction { actionType: SoftKeyAction.BackAction; onTriggered: sheet.close() }
                SoftKeys.center: SoftKeyAction {
                    actionType: SoftKeyAction.SelectAction
                    onTriggered: if (sheet._highlightedItem) sheet._activatedMenuItem(sheet._highlightedItem)
                }
                // Else the phone offers Options there: this same menu once more
                SoftKeys.right: SoftKeyAction { actionType: SoftKeyAction.CustomAction; enabled: false }
            }
            function start() { return root.mode === "off" || !root.dims ? modes.itemAt(["off", "on", "auto"].indexOf(root.mode)) : each.itemAt(root.levels.indexOf(root.current)) }
            // The words never move: what is chosen has its ring filled
            readonly property real indent: Theme.iconSizeExtraSmall + Theme.paddingLarge
            Component {
                id: ring
                Rectangle {
                    width: Theme.iconSizeExtraSmall; height: width; radius: width / 2
                    color: "transparent"; border.color: tint; border.width: 2
                    Rectangle {
                        anchors.centerIn: parent; width: Math.round(parent.width / 4) * 2; height: width; radius: width / 2
                        color: tint; opacity: on ? 1 : 0
                        Behavior on opacity { NumberAnimation { duration: 150 } }
                    }
                }
            }
            // Opened by touch, the menu does not get the keys by itself: they went on moving about the icons behind it.
            // It believes it has them, so it has to let go first; and not while it is still being opened. It is a new
            // one each time.
            onEnabledChanged: if (enabled && _open) take.restart()
            Timer { id: take; interval: 1; onTriggered: if (sheet._open) { sheet.focus = false; hold.forceActiveFocus(); sheet.grown = true } }
            // And what they reach has to be in view
            on_HighlightedItemChanged: {
                if (!_highlightedItem || !_flickable || pressed) return
                var y = _highlightedItem.mapToItem(_flickable, 0, 0).y, below = y + _highlightedItem.height - _flickable.height
                if (y < 0) _flickable.contentY += y
                else if (below > 0) _flickable.contentY += below
            }
            // The new rows too, as far as the first one stays there
            onHeightChanged: {
                if (!grown || !active || !_flickable || root.mode === "off") return
                var top = mapToItem(_flickable, 0, 0).y, more = Math.min(top, top + height - _flickable.height)
                if (more > 0) _flickable.contentY += more
            }
            Repeater {
                id: modes
                model: ["off", "on", "auto"]
                MenuItem {
                    horizontalAlignment: Text.AlignLeft
                    leftPadding: sheet.indent
                    text: root.words(modelData)
                    onClicked: root.setMode(modelData)
                    Loader { sourceComponent: ring; property bool on: root.mode === modelData; property color tint: parent.color; anchors.verticalCenter: parent.verticalCenter }
                }
            }
            Repeater {
                id: each
                model: root.dims ? root.levels : []
                MenuItem {
                    readonly property bool there: root.mode !== "off"
                    font.pixelSize: Theme.fontSizeSmall
                    height: there ? Theme.itemSizeExtraSmall : 0
                    visible: height > 0
                    opacity: there ? 1 : 0
                    clip: true
                    Behavior on height { enabled: sheet.grown; NumberAnimation { duration: 250; easing.type: Easing.InOutQuad } }
                    Behavior on opacity { enabled: sheet.grown; NumberAnimation { duration: 250 } }
                    horizontalAlignment: Text.AlignLeft
                    leftPadding: sheet.indent
                    text: root.words(modelData)
                    onClicked: root.choose(modelData)
                    Loader { sourceComponent: ring; property bool on: root.current === modelData; property color tint: parent.color; anchors.verticalCenter: parent.verticalCenter }
                }
            }
        }
    }

    KeypadSettings { id: phone }
    DisplaySettings { id: display }
    ConfigurationValue { id: level; key: "/apps/lights-cover/keypad"; defaultValue: "full" }
    ConfigurationValue { id: language; key: "/apps/lights-cover/language"; defaultValue: "" }
    ConfigurationValue { id: last; key: "/apps/lights-cover/keypad-last"; defaultValue: "full" }
}
