package com.annosoft.server.bot.sing.support;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AudioClimaxPickerTest {

    @Test
    void picksLoudestWindowAsClimax() {
        // 4Hz 采样方便构造：0~9s 安静、10~14s 高潮、15~19s 安静，取 5s 窗口应命中 10s 起
        int sampleRate = 4;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int sec = 0; sec < 20; sec++) {
            short amp = (sec >= 10 && sec < 15) ? (short) 10000 : (short) 100;
            for (int i = 0; i < sampleRate; i++) {
                writeSample(out, amp);
            }
        }
        byte[] pcm = out.toByteArray();

        assertEquals(10, AudioClimaxPicker.pickBestStartFromPcm(pcm, sampleRate, 5));
    }

    @Test
    void returnsZeroWhenAudioShorterThanWindow() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < 4 * 3; i++) {
            writeSample(out, 1000);
        }
        assertEquals(0, AudioClimaxPicker.pickBestStartFromPcm(out.toByteArray(), 4, 5));
    }

    @Test
    void returnsMinusOneForInvalidInput() {
        assertEquals(-1, AudioClimaxPicker.pickStartSecond(null, 30));
        assertEquals(-1, AudioClimaxPicker.pickStartSecond(new byte[0], 30));
        assertEquals(-1, AudioClimaxPicker.pickStartSecond(new byte[100], 0));
        assertEquals(-1, AudioClimaxPicker.pickBestStartFromPcm(null, 8000, 30));
        assertEquals(-1, AudioClimaxPicker.pickBestStartFromPcm(new byte[0], 8000, 30));
        assertEquals(-1, AudioClimaxPicker.pickBestStartFromPcm(new byte[10], 8000, 30));
    }

    private static void writeSample(ByteArrayOutputStream out, int sample) {
        byte[] bytes = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort((short) sample).array();
        out.write(bytes, 0, bytes.length);
    }
}
