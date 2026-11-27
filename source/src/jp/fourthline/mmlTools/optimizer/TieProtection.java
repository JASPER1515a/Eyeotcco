package jp.fourthline.mmlTools.optimizer;

import java.util.ArrayList;
import java.util.List;

import jp.fourthline.mmlTools.core.MMLTokenizer;
import jp.fourthline.mmlTools.core.MelodyParser;
import jp.fourthline.mmlTools.core.MMLException;
import jp.fourthline.mmlTools.core.ParserWarn3ML;

/**
 * Protect only the joins from duration regrouping. The suffix makes a join
 * opaque to patterns such as c2&c4. without hiding either note, its duration,
 * or any other command from the normal optimizer. This is an internal token;
 * it is never an MML command and is always removed before returning output.
 */
final class TieProtection {
    private final String original;
    private final char rawMarker;
    private final char editableMarker;

    TieProtection(String original) {
        this.original = original;
        // Select unused characters so even an unusual input cannot collide
        // with an internal token. No global replacement of user text is used.
        char candidate = '\ue000';
        while (original.indexOf(candidate) >= 0 || original.indexOf((char) (candidate + 1)) >= 0) {
            candidate += 2;
            if (candidate >= '\uf8fe') throw new IllegalArgumentException("No free tie token");
        }
        rawMarker = candidate;
        editableMarker = (char) (candidate + 1);
    }

    String protect() {
        if (original.indexOf('&') < 0) return original;
        List<String> tokens = new ArrayList<>();
        new MMLTokenizer(original).forEachRemaining(tokens::add);
        StringBuilder result = new StringBuilder(original.length());
        List<String> joins = new ArrayList<>();
        MelodyParser pitches = new MelodyParser("");
        int previousPitch = Integer.MIN_VALUE;
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            if (token.charAt(0) != '&') {
                boolean pitchKnown = true;
                try { pitches.noteGT(token); }
                catch (MMLException e) { pitchKnown = false; }
                catch (ParserWarn3ML e) { /* A tempo after a rest still updates parser state. */ }
                if (MMLTokenizer.isNote(token.charAt(0))) {
                    for (String join : joins) {
                        // Different pitches are inherently separate events in
                        // MMLEventParser. Only same-pitch editable joins need
                        // the redundant octave that distinguishes two blocks
                        // from one ordinary sustained duration tie.
                        if (pitchKnown && previousPitch != pitches.getNoteNumber() && join.charAt(1) == editableMarker) {
                            result.append('&').append(rawMarker).append(join.substring(2));
                        } else {
                            result.append(join);
                        }
                    }
                    joins.clear();
                    previousPitch = pitchKnown ? pitches.getNoteNumber() : Integer.MIN_VALUE;
                }
                result.append(token);
                continue;
            }
            boolean editable = false;
            for (int j = i + 1; j < tokens.size(); j++) {
                char first = tokens.get(j).charAt(0);
                if (MMLTokenizer.isNote(first) || first == '&') break;
                if (first == 'o' || first == 'O') editable = true;
            }
            // The original OxLx tokenStack assumes '&' is immediately before
            // the following note. Normalize zero-time T/V/O/L commands ahead
            // of it, so inserting a new length/octave cannot split a command.
            joins.add("&" + (editable ? editableMarker : rawMarker) + token.substring(1));
        }
        joins.forEach(result::append);
        return result.toString();
    }

    String restore(String optimized) {
        if (original.indexOf('&') < 0) return optimized;
        StringBuilder result = new StringBuilder(optimized.length());
        List<String> joins = new ArrayList<>();
        int octave = 4;
        MMLTokenizer tokenizer = new MMLTokenizer(optimized);
        while (tokenizer.hasNext()) {
            String token = tokenizer.next();
            char first = token.charAt(0);
            if (first == '&' && token.length() >= 2 &&
                    (token.charAt(1) == rawMarker || token.charAt(1) == editableMarker)) {
                joins.add(token);
                continue;
            }
            if (first == 'o' || first == 'O') {
                octave = Integer.parseInt(token.substring(1));
            } else if (first == '<') {
                octave = Math.max(0, octave - 1);
            } else if (first == '>') {
                octave = Math.min(8, octave + 1);
            }
            if (MMLTokenizer.isNote(first)) {
                // Put zero-time commands before '&'. Otherwise an optimizer's
                // newly inserted absolute octave could turn a plain duration
                // tie into an editable boundary in MMLEventParser.
                for (String join : joins) {
                    result.append('&').append(join.substring(2));
                    if (join.charAt(1) == editableMarker) result.append('o').append(octave);
                }
                joins.clear();
            }
            result.append(token);
        }
        for (String join : joins) result.append('&').append(join.substring(2));
        return result.toString();
    }
}
