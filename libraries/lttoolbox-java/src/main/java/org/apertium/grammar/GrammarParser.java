package org.apertium.grammar;

import java.util.regex.Pattern;

/**
 * @author Joan Jerez Torres, ToBeIT
 * @serial GPL 3.0
 * Port to Java language
 */

public interface GrammarParser {
    Grammar result = new Grammar();
    Pattern nrules = null;
    Pattern nrules_inv = null;

    int parse_grammar(char[] filename);
}
