package jp.fourthline.mabiicco.ui.color;

import static jp.fourthline.mabiicco.AppLanguage.text;

/** Applies only to notes in the gray theme; other themes keep their existing colors. */
public enum GrayNoteTone {
    GRAYSCALE, VIVID;

    @Override public String toString() {
        return this == GRAYSCALE
                ? text("Gray tones", "그레이톤", "グレートーン")
                : text("Vivid original colors", "선명한 기본색", "鮮やかな標準色");
    }
}
