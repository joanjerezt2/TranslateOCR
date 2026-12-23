package org.apertium.grammar;

import java.util.Arrays;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.apertium.grammar.Inlines.hash_value;
import static org.apertium.grammar.SetGrammar.*;
import static org.apertium.grammar.Strings.*;
import static org.apertium.grammar.Tag.*;
import static org.apertium.grammar.Tag.C_OPS.*;

public class ParserHelpers {

    public static int ux_isSetOp(String it) {
        switch (it.charAt(1)) {
            case 0:
                switch (it.charAt(0)) {
                    case '|':
                        return S_OR;
                    case '+':
                        return S_PLUS;
                    case '-':
                        return S_MINUS;
                    case '^':
                        return S_FAILFAST;
                    case '\\':
                        return S_SET_DIFF;
                    case '∩':
                        return S_SET_ISECT_U;
                    case '∆':
                        return S_SET_SYMDIFF_U;
                    default:
                        break;
                }
                break;
            case 'R':
            case 'r':
                switch (it.charAt(0)) {
                    case 'O':
                    case 'o':
                        if (it.charAt(2) == 0) {
                            return S_OR;
                        }
                        break;
                    default:
                        break;
                }
                break;
            default:
                break;
        }
        return S_IGNORE;
    }

    public static SetGrammar parseSet(String name, char[] p, TextualParser state) {
        Long sh = hash_value(name);

        if (ux_isSetOp(name) != S_IGNORE) {
            state.error("%s: Error: Found set operator '%S' where set name expected on line %u near `%S`!\n", name, p, 0);
        }

        boolean dollar = name.charAt(0) == '$' && name.charAt(1) == '$';
        boolean amp = name.charAt(0) == '&' && name.charAt(1) == '&';
        if ((dollar || amp) && name.length() > 2) {
		    char wname = name.charAt(2);
		    char[] wname2;
            Pattern pattern = Pattern.compile("^\\s*\\d+:\\s*(\\S+)");
            Matcher matcher = pattern.matcher(name);
            // lookingAt() analiza desde el principio de la cadena e ignora lo que sobre al final
            if (matcher.lookingAt()) {
                // Extraemos el grupo 1 correspondiente a %S
                wname2 = matcher.group(1).toCharArray();
                System.out.println("Texto extraído: " + Arrays.toString(wname2)); // Imprime: texto_destino
            } else {
                System.out.println("El formato no coincide.");
            }
            Long wrap = hash_value(String.valueOf(wname));
            SetGrammar wtmp = state.get_grammar().getSet(wrap);
            if (wtmp == null) {
                state.error("%s: Error: Attempted to reference undefined set '%S' on line %u near `%S`!\n", wname, p);
            }
            SetGrammar tmp = state.get_grammar().getSet(sh);
            if (tmp == null) {
                SetGrammar ns = state.get_grammar().allocateSet();
                ns.line = state.get_grammar().lines;
                ns.setName(name);
                assert wtmp != null;
                ns.sets.addLast(wtmp.hash);
                if (dollar) {
                    ns.type |= ST_TAG_UNIFY;
                } else {
                    ns.type |= ST_SET_UNIFY;
                }
                state.get_grammar().addSet(ns);
            }
        }
        if (state.get_grammar().set_alias.get(sh) != -1){
            sh = state.get_grammar().set_alias.get(sh);
        }
        SetGrammar tmp = state.get_grammar().getSet(sh);
        if (tmp == null) {
            if (!state.strict_tags.empty() || !state.list_tags.isEmpty()) {
                Tag tag = parseTag(name.toCharArray(), p, state);
                if (state.strict_tags.count(tag.plain_hash) || state.list_tags.count(tag.plain_hash)) {
                    SetGrammar ns = state.get_grammar().allocateSet();
                    ns.line = state.get_grammar().lines;
                    ns.setName(name);
                    state.get_grammar().addTagToSet(tag, ns);
                    state.get_grammar().addSet(ns);
                    return ns;
                }
            }
            state.error("%s: Error: Attempted to reference undefined set '%S' on line %d near `%S`!\n", name, p);
        }
        return tmp;
    }

    static Tag parseTag(String txt, int i, GrammarApplicator grammarApplicator, boolean b) {
        return new Tag();
    }

    public static Tag parseTag(char[] to, char[] p, TextualParser state){
        return parseTag(to, p, state, true);
    }

    public static Tag parseTag(char[] to, char[] p, TextualParser state, boolean unescape) {
        if (to[0] == 0) {
            state.error("%s: Error: Empty tag on line %u near `%S`! Forgot to fill in a ()?\n", p);
        }
        if (to[0] == '(') {
            state.error("%s: Error: Tag '%S' cannot start with ( on line %u near `%S`! Possible extra opening ( or missing closing ) to the left. If you really meant it, escape it as \\(.\n", to, p);
        }
        if (ux_isSetOp(Arrays.toString(to)) != S_IGNORE) {
            System.err.printf("%s: Warning: Tag '%S' on line %d looks like a set operator. Maybe you meant to do SET instead of LIST?\n",
                    state.filebase, Arrays.toString(to), state.get_grammar().lines);
            System.err.flush();
        }

        // Parse \uxxxx and \u{x} as Unicode code points
        if (Arrays.toString(to).equals("\\u")) { // TODO revisar
            char tmp_tag;
            tmp_tag.clear();
            utext_openUChars(&tmp_ut, to, u_strlen(to), &tmp_status);
            rx_u.reset(&tmp_ut);
            int l = 0;
            boolean did = false;
            while (rx_u.find()) {
                int mb = rx_u.start(0, tmp_status);
                int me = rx_u.end(0, tmp_status);
                int sb = rx_u.start(1, tmp_status);
                int se = rx_u.end(1, tmp_status);
                tmp_tag.append(to + l, to + mb);
                if (to[sb] == '{') {
                    ++sb;
                }
                if (to[se - 1] == '}') {
                    --se;
                }
                char uc = 0;
                for (int i = 0; i < (se - sb); ++i) {
                    char c = to[se - i - 1];
                    uc = switch (c) {
                        case 'a', 'A' -> (char) (uc + (10 << (i * 4)));
                        case 'b', 'B' -> (char) (uc + (11 << (i * 4)));
                        case 'c', 'C' -> (char) (uc + (12 << (i * 4)));
                        case 'd', 'D' -> (char) (uc + (13 << (i * 4)));
                        case 'e', 'E' -> (char) (uc + (14 << (i * 4)));
                        case 'f', 'F' -> (char) (uc + (15 << (i * 4)));
                        default -> (char) (uc + ((c - '0') << (i * 4)));
                    };
                }
                if (uc > 0xFFFF) {
                    uc = (char) (uc - 0x10000);
                    tmp_tag += (char) ((uc >> 10) + 0xD800);
                    tmp_tag += (char) ((uc & 0x3FF) + 0xDC00);
                }
                else {
                    tmp_tag += uc;
                }
                l = me;
                did = true;
            }
            if (did) {
                tmp_tag.append(to + l);
                to = tmp_tag;
            }
            utext_close(&tmp_ut);
        }

        boolean it;
        long thash = hash_value(Arrays.toString(to));
        if ((it = state.get_grammar().single_tags.contains(thash)) && !it.second.tag.empty() && it.second.tag == to) {
            return it.second;
        }

        Tag tag = state.get_grammar().allocateTag();
        tag.type = 0;

        if (to[0] != 0) {
		char[] tmp = to;
        int tmp_pos = 0;
            while (tmp[tmp_pos] == '^') {
                tag.type |= T_FAILFAST;
                ++tmp_pos;
            }

            int length = tmp.length;
            if(length==0){
                System.out.print("parseTag() will not work with empty strings.");
            };

            if (tmp[tmp_pos] == 'T' && tmp[tmp_pos+1] == ':') {
                System.err.printf("%s: Warning: Tag %S looks like a misattempt of template usage on line %d.\n", 
                        state.filebase, Arrays.toString(tmp), state.get_grammar().lines);
                System.err.flush();
            }

            if (tmp[0] == 'M' && tmp[1] == 'E' && tmp[2] == 'T' && tmp[3] == 'A' && tmp[4] == ':') {
                tag.type |= T_META;
                tmp_pos += 5;
                length -= 5;
            }
            if (tmp[0] == 'V' && tmp[1] == 'A' && tmp[2] == 'R' && tmp[3] == ':') {
                tag.type |= T_VARIABLE;
                tag.variable_hash = 0;
                tmp_pos += 4;
                length -= 4;
            }
            if (tmp[0] == 'L' && tmp[1] == 'V' && tmp[2] == 'A' && tmp[3] == 'R' && tmp[4] == ':') {
                tag.type |= T_LOCAL_VARIABLE;
                tmp_pos += 5;
                length -= 5;
            }
            if (tmp[0] == 'S' && tmp[1] == 'E' && tmp[2] == 'T' && tmp[3] == ':') {
                tag.type |= T_SET;
                tmp_pos += 4;
                length -= 4;
            }
            if ((tmp[0] == 'V' || tmp[0] == 'P') && tmp[1] == 'S' && tmp[2] == 'T' && tmp[3] == 'R' && tmp[4] == ':') {
                if (tmp[0] == 'P') {
                    tag.type |= T_PRESERVE_ESC;
                }
                tag.type |= T_VARSTRING;
                tag.type |= T_VSTR;
                tmp_pos += 5;

                tag.tag = new StringBuilder(Arrays.toString(tmp));
                if (tag.tag.isEmpty()) {
                    state.error("%s: Error: Parsing tag %S resulted in an empty tag on line %u near `%S` - cannot continue!\n", tag.tag.data(), p);
                }

			// goto label_isVarstring;
            }

            if ((tag.type & (T_VARIABLE | T_LOCAL_VARIABLE)) == 0 && (tmp[0] == '"' || tmp[0] == '<' || tmp[0] == '/')) {
                int oldlength = length;

                // Parse the suffixes r, i, v, l, p but max only one of each.
                while (tmp[length - 1] == 'i' || tmp[length - 1] == 'r' || tmp[length - 1] == 'v' || tmp[length - 1] == 'l' || tmp[length - 1] == 'p') {
                    if ((tag.type & T_VARSTRING) == 0 && tmp[length - 1] == 'v') {
                        tag.type |= T_VARSTRING;
                        length--;
                        continue;
                    }
                    if ((tag.type & T_REGEXP) == 0 && tmp[length - 1] == 'r') {
                        tag.type |= T_REGEXP;
                        length--;
                        continue;
                    }
                    if ((tag.type & T_CASE_INSENSITIVE) == 0 && tmp[length - 1] == 'i') {
                        tag.type |= T_CASE_INSENSITIVE;
                        length--;
                        continue;
                    }
                    if ((tag.type & T_REGEXP_LINE) == 0 && tmp[length - 1] == 'l') {
                        tag.type |= T_REGEXP;
                        tag.type |= T_REGEXP_LINE;
                        length--;
                        continue;
                    }
                    if ((tag.type & T_PRESERVE_ESC) == 0 && tmp[length - 1] == 'p') {
                        tag.type |= T_VARSTRING;
                        tag.type |= T_PRESERVE_ESC;
                        length--;
                        continue;
                    }
                    break;
                }

                if (tmp[0] == '"' && tmp[length - 1] == '"') {
                    if (tmp[1] == '<' && tmp[length - 2] == '>') {
                        tag.type |= T_WORDFORM;
                    }
                    else {
                        tag.type |= T_BASEFORM;
                    }
                }

                if ((tmp[0] == '"' && tmp[length - 1] == '"') || (tmp[0] == '<' && tmp[length - 1] == '>') || (tmp[0] == '/' && tmp[length - 1] == '/')) {
                    tag.type |= T_TEXTUAL;
                }
                else {
                    tag.type &= ~T_VARSTRING;
                    tag.type &= ~T_REGEXP;
                    tag.type &= ~T_REGEXP_LINE;
                    tag.type &= ~T_CASE_INSENSITIVE;
                    tag.type &= ~T_WORDFORM;
                    tag.type &= ~T_BASEFORM;
                    length = oldlength;
                }
            }

            for (int i = 0, oldlength = length; tmp[i] != 0 && i < oldlength; ++i) {
                if (unescape && tmp[i] == '\\') {
                    ++i;
                    --length;
                }
                if (tmp[i] == 0) {
                    break;
                }
                tag.tag.append(tmp[i]);
            }
            if (tag.tag.isEmpty()) {
                state.error("%s: Error: Parsing tag %S resulted in an empty tag on line %u near `%S` - cannot continue!\n", tag.tag.data(), p);
            }

            // ToDo: Remove for real ordered mode
            if ((tag.type & T_REGEXP_LINE) != 0) {
                final char[] uu = { '_', '_', 0 };
                final char[] rx = { '(', '?', ':', '^', '|', '$', '|', ' ', '|', ' ', '.', '+', '?', ' ', ')', 0 }; // (^|$| | .+? )
                int pos;
                while ((pos = tag.tag.indexOf(Arrays.toString(uu))) != -1) {
                    tag.tag.replace(pos, 2, rx);
                    length += size(rx) - size(uu);
                }
            }

            for (Pattern iter : state.get_grammar().regex_tags) {
                UErrorCode status = U_ZERO_ERROR;
                uregex_setText(iter, tag.tag.data(), SI32(tag.tag.size()), &status);
                if (status != U_ZERO_ERROR) {
                    state.error("%s: Error: uregex_setText(parseTag) returned %s on line %u near `%S` - cannot continue!\n", u_errorName(status), p);
                }
                status = U_ZERO_ERROR;
                if (uregex_find(iter, -1, &status)) {
                    tag.type |= T_TEXTUAL;
                }
            }
            for (Tag iter : state.get_grammar().icase_tags.get()) {
                if (ux_strCaseCompare(tag.tag, iter.tag)) {
                    tag.type |= T_TEXTUAL;
                }
            }

            if ((tag.type & (T_VARIABLE|T_LOCAL_VARIABLE)) !=0) {
                int pos = tag.tag.indexOf("=");
                if (pos != -1) {
                    tag.comparison_op = OP_EQUALS;
                    tag.variable_hash = parseTag(tag.tag.charAt(pos + 1), p, state, false).hash;
                    tag.tag.setCharAt(pos, '0');
                    tag.comparison_hash = parseTag(tag.tag.toString().toCharArray(), p, state, false).hash;
                    tag.tag.setCharAt(pos, '=');
                }
                else {
                    tag.comparison_hash = parseTag(tag.tag.toString().toCharArray(), p, state, false).hash;
                }
            }
            else {
                tag.comparison_hash = hash_value(tag.tag.toString());
            }

            if (tag.tag.charAt(0) == '<' && tag.tag.charAt(length - 1) == '>' &&
                    (tag.type & (T_CASE_INSENSITIVE | T_REGEXP | T_REGEXP_LINE | T_VARSTRING)) == 0) {
                tag.parseNumeric(true);
            }

            if (tag.tag.charAt(0) == '#') {
                int dep_self = 0;
                int dep_parent = 0;
                if (u_sscanf(tag.tag.data(), "#%i.%i", &dep_self, &dep_parent) == 2 && dep_self != 0) {
                    tag.type |= T_DEPENDENCY;
                }
                char[] local_dep_unicode = { '#', '%', 'i', '→', '%', 'i', 0 };
                if (u_sscanf_u(tag.tag.data(), local_dep_unicode, &dep_self, &dep_parent) == 2 && dep_self != 0) {
                    tag.type |= T_DEPENDENCY;
                }
            }

            switch (tag.tag.toString()) {
                case STR_ASTERIK -> tag.type |= T_ANY;
                case STR_UU_LEFT -> tag.type |= T_PAR_LEFT;
                case STR_UU_RIGHT -> tag.type |= T_PAR_RIGHT;
                case STR_UU_ENCL -> tag.type |= T_ENCL;
                case STR_UU_TARGET -> tag.type |= T_TARGET;
                case STR_UU_MARK -> tag.type |= T_MARK;
                case STR_UU_ATTACHTO -> tag.type |= T_ATTACHTO;
                case STR_UU_SAME_BASIC -> tag.type |= T_SAME_BASIC;
                case STR_UU_C1 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 1;
                }
                case STR_UU_C2 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 2;
                }
                case STR_UU_C3 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 3;
                }
                case STR_UU_C4 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 4;
                }
                case STR_UU_C5 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 5;
                }
                case STR_UU_C6 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 6;
                }
                case STR_UU_C7 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 7;
                }
                case STR_UU_C8 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 8;
                }
                case STR_UU_C9 -> {
                    tag.type |= T_CONTEXT;
                    tag.context_ref_pos = 9;
                }
            }

            if ((tag.type & T_REGEXP) != 0) {
                if (tag.tag.toString().equals(STR_RXTEXT_ANY) ||
                        tag.tag.toString().equals(STR_RXBASE_ANY) ||
                        tag.tag.toString().equals(STR_RXWORD_ANY)) {
                    // ToDo: Add a case-insensitive version of T_REGEXP_ANY for unification
                    tag.type |= T_REGEXP_ANY;
                    tag.type &= ~T_REGEXP;
                }
                else {
                    UParseError pe;
                    UErrorCode status = U_ZERO_ERROR;

                    String rt;
                    if (tag.tag.charAt(0) == '/' && tag.tag.charAt(length - 1) == '/') {
                        rt = tag.tag.substring(1, length - 1);
                    }
                    else {
                        rt += '^';
                        rt += tag.tag;
                        rt += '$';
                    }

                    if ((tag.type & T_CASE_INSENSITIVE) != 0) {
                        tag.regexp = uregex_open(rt.data(), SI32(rt.size()), UREGEX_CASE_INSENSITIVE, &pe, &status);
                    }
                    else {
                        tag.regexp = uregex_open(rt.data(), SI32(rt.size()), 0, &pe, &status);
                    }
                    if (status != U_ZERO_ERROR) {
                        state.error("%s: Error: uregex_open returned %s trying to parse tag %S on line %u near `%S` - cannot continue!\n", u_errorName(status), tag.tag.data(), p);
                    }
                }
            }
            if ((tag.type & (T_CASE_INSENSITIVE | T_REGEXP)) != 0) {
                if (tag.tag.charAt(0) == '/' && tag.tag.charAt(length - 1) == '/') {
                    tag.tag = new StringBuilder(tag.tag.length() - 1);
                }
            }
        }

        tag.type &= ~T_SPECIAL;
        if ((tag.type & MASK_TAG_SPECIAL) != 0) {
            tag.type |= T_SPECIAL;
        }

        if ((tag.type & T_VARSTRING) != 0 && (tag.type & (T_REGEXP | T_REGEXP_ANY | T_VARIABLE | T_LOCAL_VARIABLE | T_META)) != 0) {
            state.error("%s: Error: Tag %S cannot mix varstring with any other special feature on line %d near `%S`!\n", to, p);
        }

        if (!Objects.equals(tag.tag.toString(), Arrays.toString(to))) {
            tag.tag_raw = to;
        }

        return state.addTag(tag);
    }
}
