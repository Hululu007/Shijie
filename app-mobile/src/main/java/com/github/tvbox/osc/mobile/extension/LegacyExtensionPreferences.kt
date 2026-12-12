package com.github.tvbox.osc.mobile.extension

import com.orhanobut.hawk.Hawk

/** Remove retired preferences without loading the optional extension. */
fun purgeLegacyExtensionPreferences() {
    runCatching {
        val key = "douban_review_service_base"
        if (Hawk.contains(key)) Hawk.delete(key)
    }
}
