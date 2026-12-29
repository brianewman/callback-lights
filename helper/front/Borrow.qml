import Nemo.Policy 1.0

// The phone's own way to borrow the volume keys, as its camera does. While they are borrowed the phone does not
// change the volume by itself. Held, it did that faster than the page could put it back.
Permissions {
    applicationClass: "camera"
    autoRelease: true
    Resource { type: Resource.ScaleButton; optional: true }
}
