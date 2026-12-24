package com.annosoft.onebot.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * CQ 规范化单测：样本取自两家协议端真实报文形态（NapCat sub_type / LLBot subType+name），
 * 新增方言别名时在此补样本锁定行为。
 */
class OneBotCqNormalizerTest {

    @Test
    void napCatImageKeptUnchanged() {
        String raw = "[CQ:image,file=8A1F.jpg,sub_type=1,url=https://multimedia.nt.qq.com.cn/download?appid=1407&amp;fileid=xyz,file_size=1234]";
        assertEquals(raw, OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void llbotCamelSubTypeRenamed() {
        String raw = "[CQ:image,file=foo.gif,subType=1,url=https://multimedia.nt.qq.com.cn/download?appid=1407&amp;fileid=xyz,file_size=1234]";
        String expected = "[CQ:image,file=foo.gif,sub_type=1,url=https://multimedia.nt.qq.com.cn/download?appid=1407&amp;fileid=xyz,file_size=1234]";
        assertEquals(expected, OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void llbotAtNameDropped() {
        String raw = "[CQ:at,qq=10001,name=群友甲] 你好";
        assertEquals("[CQ:at,qq=10001] 你好", OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void atWithoutNameKeptUnchanged() {
        String raw = "[CQ:at,qq=10001] 你好";
        assertEquals(raw, OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void atAllKept() {
        String raw = "[CQ:at,qq=all] 通知";
        assertEquals(raw, OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void textEscapedBracketsNotTouched() {
        String raw = "看这个 &#91;CQ:at,qq=1&#93; [CQ:reply,id=123][CQ:at,qq=10001,name=bot] 帮我";
        assertEquals("看这个 &#91;CQ:at,qq=1&#93; [CQ:reply,id=123][CQ:at,qq=10001] 帮我",
                OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void mixedSegmentsNormalizedTogether() {
        String raw = "[CQ:reply,id=456][CQ:at,qq=10001,name=bot] "
                + "[CQ:image,file=a.png,subType=0,url=https://x.cn/a.png,file_size=9]";
        assertEquals("[CQ:reply,id=456][CQ:at,qq=10001] [CQ:image,file=a.png,sub_type=0,url=https://x.cn/a.png,file_size=9]",
                OneBotCqNormalizer.normalize(raw));
    }

    @Test
    void plainTextAndNullPassThrough() {
        assertEquals("普通文本 [ 方括号 ]", OneBotCqNormalizer.normalize("普通文本 [ 方括号 ]"));
        assertNull(OneBotCqNormalizer.normalize(null));
    }
}
