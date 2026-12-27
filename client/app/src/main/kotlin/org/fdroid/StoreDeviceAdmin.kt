package org.fdroid

import android.app.admin.DeviceAdminReceiver

/**
 * Lets GHT Apps be made "device owner" of a locked-down tablet (see tablets/setup-tablet.sh).
 *
 * Android lets a device owner install and update apps without asking, which it otherwise only allows
 * from Android 12. Fire tablets run Android 9 and 11. We ask for no other device policies, and this
 * does nothing unless someone sets it up over USB.
 */
class StoreDeviceAdmin : DeviceAdminReceiver()
