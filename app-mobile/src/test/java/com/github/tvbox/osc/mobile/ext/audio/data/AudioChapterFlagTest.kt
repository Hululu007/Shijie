package com.github.tvbox.osc.mobile.ext.audio.data

import com.github.tvbox.osc.mobile.reading.data.site.DrpyReadingSite
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 听书插件独立升级的兼容护栏：旧版界面没有导出 chapterFlag，
 * audio 插件必须自己解析「线路|||地址」，且结果要与宿主实现逐字一致。
 */
class AudioChapterFlagTest {
    @Test
    fun matchesReadingFormatForTaggedAndLegacyIds() {
        for (id in listOf("线路一|||url|||extra", "|||url", "https://example.org/audio", "")) {
            assertEquals(id, DrpyReadingSite.chapterFlag(id), AudioRepository.chapterFlag(id))
        }
    }
}
