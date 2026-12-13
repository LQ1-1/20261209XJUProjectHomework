package com.examtracker.common.directory;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.text.Normalizer;
import java.util.Locale;

public record Names(@Size(max = 128) String zh, @NotBlank @Size(max = 128) String en,
                    @Size(max = 128) String de, @Size(max = 128) String local) {
    public Names {
        zh = clean(zh);
        en = clean(en);
        de = clean(de);
        local = clean(local);
    }

    public static String clean(String value) {
        return value == null || value.isBlank() ? null : Normalizer.normalize(value.strip(), Normalizer.Form.NFC);
    }

    public String display(Locale locale) {
        String translation = switch (locale.getLanguage()) {
            case "zh" -> zh;
            case "de" -> de;
            default -> en;
        };
        if (translation != null) return translation;
        return local == null ? en : local;
    }
}
