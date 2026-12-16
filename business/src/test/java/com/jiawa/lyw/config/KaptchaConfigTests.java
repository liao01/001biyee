package com.jiawa.lyw.config;

import com.google.code.kaptcha.impl.DefaultKaptcha;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class KaptchaConfigTests {

    @Test void bothCaptchaBeansUseTheSecureTextProducer() {
        KaptchaConfig config = new KaptchaConfig();
        for (DefaultKaptcha kaptcha : new DefaultKaptcha[]{config.getDefaultKaptcha(), config.getWebKaptcha()}) {
            assertInstanceOf(SecureKaptchaTextProducer.class, kaptcha.getConfig().getTextProducerImpl());
        }
    }

    @Test void producedTextKeepsConfiguredLengthAndAlphabetAndVaries() {
        DefaultKaptcha kaptcha = new KaptchaConfig().getWebKaptcha();
        int length = kaptcha.getConfig().getTextProducerCharLength();
        String alphabet = new String(kaptcha.getConfig().getTextProducerCharString());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 50; i++) {
            String text = kaptcha.createText();
            assertEquals(length, text.length());
            text.chars().forEach(c -> assertTrue(alphabet.indexOf(c) >= 0));
            seen.add(text);
        }
        assertTrue(seen.size() > 1);
    }
}
