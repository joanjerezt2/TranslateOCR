package org.apertium.grammar;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static org.apertium.grammar.ContextualTest.POS_64BIT;
import static org.apertium.grammar.Grammar.trie_unserialize;
import static org.apertium.grammar.Inlines.*;
import static org.apertium.grammar.Strings.*;
import static org.apertium.grammar.Strings.Keywords.K_IGNORE;
import static org.apertium.grammar.Tag.T_CASE_INSENSITIVE;
import static org.apertium.utils.IOUtils.inputStreamToByteBuffer;

/**
 * @author Joan Jerez Torres, ToBeIT
 * @serial GPL 3.0
 * Port to Java language
 */

public class BinaryGrammar implements GrammarParser {

    Grammar grammar;
    int verbosity = 0;

    int BINF_DEP = 1;
    int BINF_PREFIX       = (1 <<  1);
    int BINF_SUB_LTR      = (1 <<  2);
    int BINF_TAGS         = (1 <<  3);
    int BINF_REOPEN_MAP   = (1 <<  4);
    int BINF_PREF_TARGETS = (1 <<  5);
    int BINF_ENCLS        = (1 <<  6);
    int BINF_ANCHORS      = (1 <<  7);
    int BINF_SETS         = (1 <<  8);
    int BINF_DELIMS       = (1 <<  9);
    int BINF_SOFT_DELIMS  = (1 << 10);
    int BINF_CONTEXTS     = (1 << 11);
    int BINF_RULES        = (1 << 12);
    int BINF_RELATIONS    = (1 << 13);
    int BINF_BAG          = (1 << 14);
    int BINF_ORDERED      = (1 << 15);
    int BINF_TEXT_DELIMS  = (1 << 16);
    int BINF_ADDCOHORT_ATTACH = (1 << 17);

    int BIN_REV_ANCIENT = 10297;
    int BIN_REV_CMDARGS = 13898;

    int CG3_TOO_OLD = 10373;
    int CG3_FEATURE_REV = 13898;

    Map<ContextualTest, Long> deferred_tmpls = new HashMap<>();
    Map<ContextualTest, List<Integer>> deferred_ors = new HashMap<>();

    public BinaryGrammar(Grammar result) {
        grammar = result;
    }

    public void setVerbosity(int v) {
        verbosity = v;
    }

    @Override
    public int parse_grammar(char[] filename) {
        if (grammar == null) {
            System.err.print("Error: Cannot parse into nothing - hint: call setResult() before trying.\n");
            System.exit(1);
        }

        Path path = Paths.get(Arrays.toString(filename));
        long stSize;

        try {
            // Equivalente a 'stat(filename, &_stat)' -> Obtiene el tamaño en bytes
            stSize = Files.size(path);
            grammar.grammar_size = stSize; // En Java, size_t suele mapearse a long
        } catch (IOException e) {
            // Si Files.size() falla, equivale a (error != 0)
            // Nota: ux_stderr se mapea habitualmente a System.err en Java
            System.err.printf("Error: Cannot stat %s due to error - bailing out!\n", Arrays.toString(filename));
            // Equivalente a CG3Quit(1) para terminar el proceso de forma abrupta
            System.exit(1);
        }

        // Equivalente a 'std::ifstream input' configurado con excepciones y modo binario
        // 'try-with-resources' asegura que el inputstream se cierre automáticamente al terminar el bloque,
        // emulando el comportamiento del destructor de ifstream en C++.
        try (InputStream input = Files.newInputStream(path)) {
            // Aquí dentro puedes leer de 'input' de forma binaria.
            // En Java, los métodos de InputStream lanzan una IOException si hay algún error o fin de archivo inesperado,
            // cumpliendo la misma función que 'input.exceptions(...)'.
            return parse_grammar(input);
        } catch (IOException e) {
            // Manejar fallos de lectura o error al abrir el archivo aquí si es necesario
            System.err.print(e.getMessage());
        }
        return 0;
    }

    int parse_grammar(InputStream input) throws IOException {
            int u32tmp;
            byte[] buffer;

            try{
                ByteBuffer b = inputStreamToByteBuffer(input);
                b.mark();
                byte[] header = new byte[4];
                b.get(header);
                cbuffers.addFirst(header);
            } catch (IOException e) {
                System.err.println("Error: Error reading first 4 bytes from grammar!");
                System.exit(1);
            }

            if (!is_cg3b(cbuffers.getFirst())) {
                System.err.print("Error: Grammar does not begin with magic bytes - cannot load as binary!\n");
                System.exit(1);
            }

            DataInputStream d_input = new DataInputStream(input); 

            int bin_revision = d_input.readInt(); // Equivalente a readBE<int32_t> / readBE<uint32_t>
            if (bin_revision <= BIN_REV_ANCIENT) {
                if (verbosity >= 1) {
                    System.err.printf("Warning: Grammar revision is %d, but current format is %d or later. " +
                            "Please recompile the binary grammar with latest CG-3.\n", bin_revision, CG3_FEATURE_REV);
                    System.err.flush();
                }
                input.reset();
                return readBinaryGrammar_10043(input);
            }
            if (bin_revision < CG3_TOO_OLD) {
                System.err.printf("Error: Grammar revision is %d, but this loader requires %d or later!\n", bin_revision, CG3_TOO_OLD);
                System.exit(1);
            }
            if (bin_revision > CG3_FEATURE_REV) {
                System.err.printf("Error: Grammar revision is %d, but this loader only knows up to revision %d!\n", bin_revision, CG3_FEATURE_REV);
                System.exit(1);
            }

            grammar.is_binary = true;

            int fields = d_input.readInt();

            grammar.has_dep = (fields & BINF_DEP) != 0;
            grammar.sub_readings_ltr = (fields & BINF_SUB_LTR) != 0;
            grammar.has_relations = (fields & BINF_RELATIONS) != 0;
            grammar.has_bag_of_tags = (fields & BINF_BAG) != 0;
            grammar.ordered = (fields & BINF_ORDERED) != 0;
            grammar.addcohort_attach = (fields & BINF_ADDCOHORT_ATTACH) != 0;

            if ((fields & BINF_PREFIX) != 0) {
                u32tmp = d_input.readInt(); // Equivalente a readBE<uint32_t>(input)
                if (u32tmp > 0) {
                    buffer = new byte[(int) u32tmp];
                    d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                    // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                    String decoded = new String(buffer, StandardCharsets.UTF_8);
                    if (!decoded.isEmpty()) {
                        grammar.mapping_prefix = decoded.charAt(0);
                    }
                }
            }

            if (bin_revision >= BIN_REV_CMDARGS) {
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    buffer = new byte[u32tmp];
                    d_input.readFully(buffer);
                    grammar.cmdargs = new String(buffer, StandardCharsets.UTF_8);
                }

                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    /* C++ grammar.cmdargs_override.resize(u32tmp);
                    input.read(grammar.cmdargs_override, u32temp); */
                    buffer = new byte[u32tmp];
                    d_input.readFully(buffer);
                    grammar.cmdargs_override = new String(buffer, StandardCharsets.UTF_8);
                }
            }

            // Keep track of which sets that the varstring tags used; we can't just assign them as sets are not loaded yet
            Map<Integer, List<Integer>> tag_varsets  = new TreeMap<>();

            u32tmp = 0;
            if ((fields & BINF_TAGS) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_single_tags = u32tmp;
            grammar.num_tags = num_single_tags;
            grammar.single_tags_list = grammar.single_tags_list.subList(0,num_single_tags);
            for (int i = 0; i < num_single_tags; ++i) {
                Tag t = grammar.allocateTag();

                fields = d_input.readInt();

                if ((fields & 1) != 0) {
                    t.number = d_input.readInt();
                }
                if ((fields & (1 << 1)) != 0) {
                    t.hash = d_input.readInt();
                }
                if ((fields & (1 << 2)) != 0) {
                    t.plain_hash = d_input.readInt();
                }
                if ((fields & (1 << 3)) != 0) {
                    t.seed = d_input.readInt();
                }
                if ((fields & (1 << 4)) != 0) {
                    t.type = d_input.readInt();
                }

                if ((fields & (1 << 5)) != 0) {
                    t.comparison_hash = d_input.readInt();
                }
                if ((fields & (1 << 6)) != 0) {
                    t.comparison_op = Tag.C_OPS.values()[d_input.readInt()];
                }
                if ((fields & (1 << 7)) != 0) {
                    t.comparison_val = d_input.readInt();
                    if (t.comparison_val <= Integer.MIN_VALUE) {
                        t.comparison_val = NUMERIC_MIN;
                    }
                    if (t.comparison_val >= Integer.MAX_VALUE) {
                        t.comparison_val = NUMERIC_MAX;
                    }
                }
                if ((fields & (1 << 12)) != 0) {
                    t.comparison_val = Inlines.readDoubleBE(d_input);
                }

                if ((fields & (1 << 8)) != 0) {
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        buffer = new byte[u32tmp];
                        d_input.readFully(buffer);
                        String decoded = new String(buffer, StandardCharsets.UTF_8);
                        if (!decoded.isEmpty()) {
                            gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                            t.tag = new StringBuilder(gbuffers.getFirst());
                        }
                    }
                }

                if ((fields & (1 << 9)) != 0) {
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        buffer = new byte[u32tmp];
                        d_input.readFully(buffer);
                        String decoded = new String(buffer, StandardCharsets.UTF_8);
                        if (!decoded.isEmpty()) {
                            gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                            t.tag = new StringBuilder(gbuffers.getFirst());
                        }

                        try {
                            if ((t.type & T_CASE_INSENSITIVE) != 0) {
                                int flags = Pattern.CASE_INSENSITIVE;
                                // C++ t.regexp = uregex_open(&gbuffers[0][0], i32tmp, UREGEX_CASE_INSENSITIVE, &pe, &status);
                                t.regexp = Pattern.compile(gbuffers.getFirst(), flags);
                            }
                            else {
                                t.regexp = Pattern.compile(gbuffers.getFirst());
                                // C++ t.regexp = uregex_open(&gbuffers[0][0], i32tmp, 0, &pe, &status);
                            }
                        }
                        catch (PatternSyntaxException pse){
                                System.err.printf("Error: uregex_open returned %s trying to parse tag %S - cannot continue!\n",
                                        pse.getDescription(), t.tag);
                                System.exit(1);
                            }
                        }
                }

                if ((fields & (1 << 10)) != 0) {
                    int num = d_input.readInt();
                    t.allocateVsSets();
                    for (i = 0; i < num; ++i) {
                        u32tmp = d_input.readInt();
                        // C++  tag_varsets[t->number].push_back(u32tmp);
                        tag_varsets.computeIfAbsent(t.number, k -> new ArrayList<>()).addLast(u32tmp);

                    }
                }
                if ((fields & (1 << 11)) != 0) {
                    int num = d_input.readInt();
                    t.allocateVsNames();
                    for (i = 0; i < num; ++i) {
                        u32tmp = d_input.readInt();
                        if (u32tmp != 0) {
                            buffer = new byte[u32tmp];
                            d_input.readFully(buffer);
                            String decoded = new String(buffer, StandardCharsets.UTF_8);
                            if (!decoded.isEmpty()) {
                                // C++ i32tmp = ucnv_toUChars(conv, &gbuffers[0][0], CG3_BUFFER_SIZE - 1, &cbuffers[0][0], u32tmp, &err);
                                gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                            }
                            t.vs_names.addLast(gbuffers.getFirst());
                        }
                    }
                }
                // 1 << 12 used earlier
                if ((fields & (1 << 13)) != 0) {
                    t.variable_hash = d_input.readInt();
                }
                if ((fields & (1 << 14)) != 0) {
                    t.context_ref_pos = d_input.readInt();
                }

                grammar.single_tags.put(t.hash, t);
                grammar.single_tags_list.set(t.number, t);
                if (t.tag.length()== 1 && t.tag.charAt(0) == '*') {
                    grammar.tag_any = t.hash;
                }
            }

            u32tmp = 0;
            if ((fields & BINF_REOPEN_MAP) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_remaps = u32tmp;
            for (int i = 0; i < num_remaps; ++i) {
                u32tmp = d_input.readInt();
                grammar.reopen_mappings.insert(u32tmp);
            }

            u32tmp = 0;
            if ((fields & BINF_PREF_TARGETS) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_pref_targets = u32tmp;
            for (int i = 0; i < num_pref_targets; ++i) {
                u32tmp = d_input.readInt();
                grammar.preferred_targets.addLast((long) u32tmp);
            }

            u32tmp = 0;
            if ((fields & BINF_ENCLS) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_par_pairs = u32tmp;
            for (int i = 0; i < num_par_pairs; ++i) {
                long left = d_input.readInt();
                long right = d_input.readInt();
                grammar.parentheses.put(left, right);
                grammar.parentheses_reverse.put(right, left);
            }

            u32tmp = 0;
            if ((fields & BINF_ANCHORS) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_par_anchors = u32tmp;
            for (int i = 0; i < num_par_anchors; ++i) {
                long left = d_input.readInt();
                int right = d_input.readInt();
                grammar.anchors.put(left, right);
            }

            u32tmp = 0;
            if ((fields & BINF_SETS) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_sets = u32tmp;
            grammar.sets_list = grammar.sets_list.subList(0, num_sets);
            for (int i = 0; i < num_sets; ++i) {
                SetGrammar s = grammar.allocateSet();

                fields = d_input.readInt();

                if ((fields & 1) != 0) {
                    s.number = d_input.readInt();
                }
                if ((fields & (1 << 1)) != 0) {
                    s.type = d_input.readInt();
                }
                if ((fields & (1 << 2)) != 0) {
                    s.type = d_input.readUnsignedByte(); // // Equivalente a readBE<int8_t> / readBE<uint8_t>
                }

                if ((fields & (1 << 3)) != 0) {
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        trie_unserialize(s.trie, input, grammar, u32tmp);
                    }
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        trie_unserialize(s.trie_special, input, grammar, u32tmp);
                    }
                }
                if ((fields & (1 << 4)) != 0) {
                    u32tmp = d_input.readInt();
                    int num_set_ops = u32tmp;
                    for (int j = 0; j < num_set_ops; ++j) {
                        u32tmp = d_input.readInt();
                        s.set_ops.addLast(u32tmp);
                    }
                }
                if ((fields & (1 << 5)) != 0) {
                    u32tmp = d_input.readInt();
                    num_sets = u32tmp;
                    for (int j = 0; j < num_sets; ++j) {
                        u32tmp = d_input.readInt();
                        s.sets.addLast((long) u32tmp);
                    }
                }
                if ((fields & (1 << 6)) != 0) {
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        buffer = new byte[u32tmp];
                        d_input.readFully(buffer);
                        String decoded = new String(buffer, StandardCharsets.UTF_8);
                        if (!decoded.isEmpty()) {
                            // C++ i32tmp = ucnv_toUChars(conv, &gbuffers[0][0], CG3_BUFFER_SIZE - 1, &cbuffers[0][0], u32tmp, &err);
                            gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                        }
                        s.setName(gbuffers.getFirst());
                    }
                }
                grammar.sets_list.set((int) s.number, s);
            }

            // Actually assign sets to the varstring tags now that sets are loaded
            for (Map.Entry<Integer, List<Integer>> iter : tag_varsets.entrySet()) {
                Tag t = grammar.single_tags_list.get(iter.getKey());
                for (int uit : iter.getValue()) {
                    SetGrammar s = grammar.sets_list.get(uit);
                    t.vs_sets.addLast(s);
                }
            }

            if ((fields & BINF_DELIMS) != 0) {
                u32tmp = d_input.readInt();
                grammar.delimiters = grammar.sets_list.get(u32tmp);
            }

            if ((fields & BINF_SOFT_DELIMS) != 0) {
                u32tmp = d_input.readInt();
                grammar.soft_delimiters = grammar.sets_list.get(u32tmp);
            }

            if ((fields & BINF_TEXT_DELIMS) != 0) {
                u32tmp = d_input.readInt();
                grammar.text_delimiters = grammar.sets_list.get(u32tmp);
            }

            u32tmp = 0;
            if ((fields & BINF_CONTEXTS) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_contexts = u32tmp;
            for (int i = 0; i < num_contexts; ++i) {
                ContextualTest t = readContextualTest(input);
                grammar.contexts.put(t.hash, t);
            }

            u32tmp = 0;
            if ((fields & BINF_RULES) != 0) {
                u32tmp = d_input.readInt();
            }
            int num_rules = u32tmp;
            grammar.rule_by_number = grammar.rule_by_number.subList(0, num_rules);
            for (int i = 0; i < num_rules; ++i) {
                Rule r = grammar.allocateRule();

                fields = d_input.readInt();

                if ((fields & 1) != 0) {
                    r.section = d_input.readInt();
                }
                if ((fields & (1 << 1)) != 0) {
                    r.type = Strings.Keywords.values()[d_input.readInt()];
                }
                if ((fields & (1 << 2)) != 0) {
                    r.line = d_input.readInt();
                }
                if ((fields & (1 << 3)) != 0) {
                    if ((fields & (1 << 16)) != 0) {
                        r.flags = d_input.readLong(); // Equivalente a readBE<int64_t> / readBE<uint64_t>
                    }
                    else {
                        r.flags = d_input.readInt();
                    }
                }
                if ((fields & (1 << 4)) != 0) {
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        buffer = new byte[u32tmp];
                        d_input.readFully(buffer);
                        String decoded = new String(buffer, StandardCharsets.UTF_8);
                        if (!decoded.isEmpty()) {
                            // C++ i32tmp = ucnv_toUChars(conv, &gbuffers[0][0], CG3_BUFFER_SIZE - 1, &cbuffers[0][0], u32tmp, &err);
                            gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                        }
                        r.setName(gbuffers.getFirst());
                    }
                }
                if ((fields & (1 << 5)) != 0) {
                    r.target = d_input.readInt();
                }
                if ((fields & (1 << 6)) != 0) {
                    u32tmp = d_input.readInt();
                    r.wordform = grammar.single_tags_list.get(u32tmp);
                }
                if ((fields & (1 << 7)) != 0) {
                    r.varname = d_input.readInt();
                }
                if ((fields & (1 << 8)) != 0) {
                    r.varvalue = d_input.readInt();
                }
                if ((fields & (1 << 9)) != 0) {
                    u32tmp = d_input.readInt();
                    int v = u32tmp;
                    if ((u32tmp & (1 << 31)) != 0) {
                        u32tmp &= ~(1 << 31);
                        v = u32tmp;
                        v = -v;
                    }
                    r.sub_reading = v;
                }
                if ((fields & (1 << 10)) != 0) {
                    r.childset1 = d_input.readInt();
                }
                if ((fields & (1 << 11)) != 0) {
                    r.childset2 = d_input.readInt();
                }
                if ((fields & (1 << 12)) != 0) {
                    u32tmp = d_input.readInt();
                    r.maplist = grammar.sets_list.get(u32tmp);
                }
                if ((fields & (1 << 13)) != 0) {
                    u32tmp = d_input.readInt();
                    r.sublist = grammar.sets_list.get(u32tmp);
                }
                if ((fields & (1 << 14)) != 0) {
                    r.number = d_input.readInt();
                }

                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    r.dep_target = grammar.contexts.get((long) u32tmp);
                }

                u32tmp = d_input.readInt();
                int num_dep_tests = u32tmp;
                for (int j = 0; j < num_dep_tests; ++j) {
                    u32tmp = d_input.readInt();
                    ContextualTest t = grammar.contexts.get((long) u32tmp);
                    r.addContextualTest(t, r.dep_tests);
                }

                u32tmp = d_input.readInt();
                int num_tests = u32tmp;
                for (int j = 0; j < num_tests; ++j) {
                    u32tmp = d_input.readInt();
                    ContextualTest t = grammar.contexts.get((long) u32tmp);
                    r.tests = r.addContextualTest(t, r.tests);
                }

                if ((fields & (1 << 15)) != 0) {
                    u32tmp = d_input.readInt();
                    int num_sub_rules = u32tmp;
                    for (int j = 0; j < num_sub_rules; ++j) {
                        u32tmp = d_input.readInt();
                        r.sub_rules.addLast(grammar.rule_by_number.get(u32tmp));
                    }
                }

                // Asumiendo que 'nrules' y 'nrulesInv' son de tipo java.util.regex.Pattern (o null si no se definieron)
                if (nrules != null) {
                    if (!nrules.matcher(r.name).find()) {
                        r.type = K_IGNORE; // O tu enum/constante equivalente (ej. RuleType.K_IGNORE)
                    }
                }

                if (nrules_inv != null) {
                    // C++ uregex_setText(nrules_inv, r->name.c_str(), SI32(r->name.size()), &status);
                    // if (uregex_find(nrules_inv, -1, &status)) {
                    if (nrules_inv.matcher(r.name).find()) {
                        r.type = K_IGNORE;
                    }
                }

                grammar.rule_by_number.set(r.number, r);
            }

            // Bind the templates to where they are used
            for (Map.Entry<ContextualTest, Long> it : deferred_tmpls.entrySet()) {
                it.getKey().tmpl = grammar.contexts.get(it.getValue());
            }

            // Bind the OR'ed contexts to where they are used
            for (Map.Entry<ContextualTest, List<Integer>> it : deferred_ors.entrySet()) {
                for (long orit : it.getValue()) {
                    it.getKey().ors.addLast(grammar.contexts.get(orit));
                }
            }
            return 0;
    }

    ContextualTest readContextualTest(InputStream input) throws IOException {
        ContextualTest t = grammar.allocateContextualTest();
        int u32tmp;
        DataInputStream d_input = new DataInputStream(input);
        int fields = d_input.readInt();

        if ((fields & 1) != 0) {
            t.hash = d_input.readInt();
        }
        if ((fields & (1 << 1)) != 0) {
            t.pos = d_input.readInt();
            if ((t.pos & POS_64BIT) != 0) {
                u32tmp = d_input.readInt();
                t.pos |= (long) u32tmp << 32;
            }
        }
        if ((fields & (1 << 2)) != 0) {
            t.offset = d_input.readInt();
        }
        if ((fields & (1 << 3)) != 0) {
            u32tmp = d_input.readInt();
            deferred_tmpls.put(t, (long) u32tmp);
        }
        if ((fields & (1 << 4)) != 0) {
            t.target = d_input.readInt();
        }
        if ((fields & (1 << 5)) != 0) {
            t.line = d_input.readInt();
        }
        if ((fields & (1 << 6)) != 0) {
            t.relation = d_input.readInt();
        }
        if ((fields & (1 << 7)) != 0) {
            t.barrier = d_input.readInt();
        }
        if ((fields & (1 << 8)) != 0) {
            t.cbarrier = d_input.readInt();
        }
        if ((fields & (1 << 9)) != 0) {
            t.offset_sub = d_input.readInt();
        }
        if ((fields & (1 << 12)) != 0) {
            t.jump_pos = d_input.readInt();
        }
        if ((fields & (1 << 10)) != 0) {
            int num_ors = d_input.readInt();
            for (int i = 0; i < num_ors; ++i) {
                u32tmp = d_input.readInt();
                deferred_ors.get(t).addLast(u32tmp);
            }
        }
        if ((fields & (1 << 11)) != 0) {
            u32tmp = d_input.readInt();
            t.linked = grammar.contexts.get((long) u32tmp);
        }

        return t;
    }

    /* BinaryGrammar_read_10043.cpp */

    static ThreadLocal<List<ContextualTest>> contexts_list;
    static ThreadLocal<Map<Long, ContextualTest>> templates;

    private int readBinaryGrammar_10043(InputStream input) throws IOException {

        if (input == null) {
            System.err.print("Error: Input is null - cannot read from nothing!\n");
            System.exit(1);
        }
        if (grammar == null) {
            System.err.print("Error: No grammar provided - cannot continue!\n");
            System.exit(1);
        }

        int u32tmp;
        byte[] buffer;

        try{
            ByteBuffer b = inputStreamToByteBuffer(input);
            b.mark();
            byte[] header = new byte[4];
            b.get(header);
            cbuffers.addFirst(header);
        } catch (IOException e) {
            System.err.println("Error: Error reading first 4 bytes from grammar!");
            System.exit(1);
        }

        if (!is_cg3b(cbuffers.getFirst())) {
            System.err.print("Error: Grammar does not begin with magic bytes - cannot load as binary!\n");
            System.exit(1);
        }

        DataInputStream d_input = new DataInputStream(input);

        u32tmp = d_input.readInt();
        if (u32tmp < 10043) {
            System.err.printf("Error: Grammar revision is %d, but this loader requires %d or later!\n", u32tmp, 10043);
            System.exit(1);
        }

        grammar.is_binary = true;

        int fields = d_input.readInt();

        grammar.has_dep = (fields & 1) != 0;
        grammar.sub_readings_ltr = (fields & (1 << 2)) != 0;
        grammar.has_relations = (fields & (1 << 13)) != 0;

        if ((fields & (1 << 1)) != 0) {
            u32tmp = d_input.readInt();
            if (u32tmp > 0) {
                buffer = new byte[u32tmp];
                d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                String decoded = new String(buffer, StandardCharsets.UTF_8);
                if (!decoded.isEmpty()) {
                    grammar.mapping_prefix = decoded.charAt(0);
                }
            }
        }

        // Keep track of which sets that the varstring tags used; we can't just assign them as sets are not loaded yet
        Map<Integer, List<Integer>> tag_varsets = new TreeMap<>();

        u32tmp = 0;
        if ((fields & (1 << 3)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_single_tags = u32tmp;
        grammar.num_tags = num_single_tags;
        grammar.single_tags_list = grammar.single_tags_list.subList(0, num_single_tags);
        for (int i = 0; i < num_single_tags; ++i) {
            Tag t = grammar.allocateTag();
            fields = d_input.readInt();
            if ((fields & (1)) != 0) {
                t.number = d_input.readInt();
            }
            if ((fields & (1 << 1)) != 0) {
                t.hash = d_input.readInt();
            }
            if ((fields & (1 << 2)) != 0) {
                t.plain_hash = d_input.readInt();
            }
            if ((fields & (1 << 3)) != 0) {
                t.seed = d_input.readInt();
            }
            if ((fields & (1 << 4)) != 0) {
                t.type = d_input.readInt();
            }

            if ((fields & (1 << 5)) != 0) {
                t.comparison_hash = d_input.readInt();
            }
            if ((fields & (1 << 6)) != 0) {
                t.comparison_op = Tag.C_OPS.values()[d_input.readInt()];
            }
            if ((fields & (1 << 7)) != 0) {
                t.comparison_val = d_input.readInt();
                if (t.comparison_val <= Integer.MIN_VALUE) {
                    t.comparison_val = NUMERIC_MIN;
                }
                if (t.comparison_val >= Integer.MAX_VALUE) {
                    t.comparison_val = NUMERIC_MAX;
                }
            }

            if ((fields & (1 << 8)) != 0) {
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    buffer = new byte[u32tmp];
                    d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                    // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                    String decoded = new String(buffer, StandardCharsets.UTF_8);
                    if (!decoded.isEmpty()) {
                        gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                    }
                    t.tag = new StringBuilder(gbuffers.getFirst());
                }
            }

            if ((fields & (1 << 9)) != 0) {
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    buffer = new byte[u32tmp];
                    d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                    // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                    String decoded = new String(buffer, StandardCharsets.UTF_8);
                    if (!decoded.isEmpty()) {
                        gbuffers.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                    }
                    try{
                        if ((t.type & T_CASE_INSENSITIVE) != 0) {
                            int flags = Pattern.CASE_INSENSITIVE;
                            t.regexp = Pattern.compile(gbuffers.getFirst(), flags);
                            // C++ t->regexp = uregex_open(&gbuffers[0][0], i32tmp, UREGEX_CASE_INSENSITIVE, &pe, &status);
                        }
                        else {
                            t.regexp = Pattern.compile(gbuffers.getFirst());
                            // C++ t->regexp = uregex_open(&gbuffers[0][0], i32tmp, 0, &pe, &status);
                        }
                    }
                    catch(PatternSyntaxException pse){
                        System.err.printf("Error: uregex_open returned %s trying to parse tag %S - cannot continue!\n", pse.getDescription(), t.tag);
                        System.exit(1);
                    }
                }
            }

            if ((fields & (1 << 10)) != 0) {
                int num = d_input.readInt();
                t.allocateVsSets();
                for (i = 0; i < num; ++i) {
                    u32tmp = d_input.readInt();
                    List<Integer> varset = tag_varsets.get(t.number);
                    varset.addLast(u32tmp);
                    tag_varsets.put(t.number, varset);
                }
            }
            if ((fields & (1 << 11)) != 0) {
                int num = d_input.readInt();
                t.allocateVsNames();
                for (i = 0; i < num; ++i) {
                    u32tmp = d_input.readInt();
                    if (u32tmp != 0) {
                        buffer = new byte[u32tmp];
                        d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                        // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                        String decoded = new String(buffer, StandardCharsets.UTF_8);
                        if (!decoded.isEmpty()) {
                            t.vs_names.addFirst(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                        }
                    }
                }
            }

            grammar.single_tags.put(t.hash, t);
            grammar.single_tags_list.set(t.number, t);
            if (t.tag.length() == 1 && t.tag.charAt(0) == '*') {
                grammar.tag_any = t.hash;
            }
        }

        u32tmp = 0;
        if ((fields & (1 << 5)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_pref_targets = u32tmp;
        for (int i = 0; i < num_pref_targets; ++i) {
            u32tmp = d_input.readInt();
            grammar.preferred_targets.addLast((long) u32tmp);
        }

        u32tmp = 0;
        if ((fields & (1 << 6)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_par_pairs = u32tmp;
        for (int i = 0; i < num_par_pairs; ++i) {
            long left = d_input.readInt();
            long right = d_input.readInt();
            grammar.parentheses.put(left, right);
            grammar.parentheses_reverse.put(right, left);
        }

        u32tmp = 0;
        if ((fields & (1 << 7)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_par_anchors = u32tmp;
        for (int i = 0; i < num_par_anchors; ++i) {
            long left = d_input.readInt();
            int right = d_input.readInt();
            grammar.anchors.put(left, right);
        }

        u32tmp = 0;
        if ((fields & (1 << 8)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_sets = u32tmp;
        grammar.sets_list = grammar.sets_list.subList(0, num_sets);
        for (int i = 0; i < num_sets; ++i) {
            SetGrammar s = grammar.allocateSet();

            fields = d_input.readInt();

            if ((fields & 1) != 0) {
                s.number = d_input.readInt();
            }
            if ((fields & (1 << 1)) != 0) {
                s.hash = d_input.readInt();
            }
            if ((fields & (1 << 2)) != 0) {
                s.type = d_input.readUnsignedByte();
            }

            if ((fields & (1 << 3)) != 0) {
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    trie_unserialize(s.trie, input, grammar, u32tmp);
                }
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    trie_unserialize(s.trie_special, input, grammar, u32tmp);
                }
            }
            if ((fields & (1 << 4)) != 0) {
                u32tmp = d_input.readInt();
                int num_set_ops = u32tmp;
                for (int j = 0; j < num_set_ops; ++j) {
                    u32tmp = d_input.readInt();
                    s.set_ops.addLast(u32tmp);
                }
            }
            if ((fields & (1 << 5)) != 0) {
                num_sets = d_input.readInt();
                for (int j = 0; j < num_sets; ++j) {
                    u32tmp = d_input.readInt();
                    s.sets.addLast((long) u32tmp);
                }
            }
            if ((fields & (1 << 6)) != 0) {
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    buffer = new byte[u32tmp];
                    d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                    // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                    String decoded = new String(buffer, StandardCharsets.UTF_8);
                    if (!decoded.isEmpty()) {
                        s.setName(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                    }
                }
            }
            grammar.sets_by_contents.put(s.hash, s);
            grammar.sets_list.add((int) s.number, s);
        }

        // Actually assign sets to the varstring tags now that sets are loaded
        for (Map.Entry<Integer, List<Integer>> iter : tag_varsets.entrySet()) {
            Tag t = grammar.single_tags_list.get(iter.getKey());
            for (int uit : iter.getValue()) {
                SetGrammar s = grammar.sets_list.get(uit);
                t.vs_sets.addLast(s);
            }
        }

        if ((fields & (1 << 9)) != 0) {
            u32tmp = d_input.readInt();
            grammar.delimiters = grammar.sets_by_contents.get((long) u32tmp);
        }

        if ((fields & (1 << 10)) != 0) {
            u32tmp = d_input.readInt();
            grammar.soft_delimiters = grammar.sets_by_contents.get((long) u32tmp);
        }

        u32tmp = 0;
        if ((fields & (1 << 11)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_contexts = u32tmp;
        contexts_list.set(contexts_list.get().subList(0, num_contexts));
        for (int i = 0; i < num_contexts; ++i) {
            ContextualTest t = readContextualTest_10043(input);
            grammar.contexts.put(t.hash, t);
            contexts_list.get().add(i, t);
        }

        u32tmp = 0;
        if ((fields & (1 << 12)) != 0) {
            u32tmp = d_input.readInt();
        }
        int num_rules = u32tmp;
        grammar.rule_by_number = grammar.rule_by_number.subList(0, num_rules);
        for (int i = 0; i < num_rules; ++i) {
            Rule r = grammar.allocateRule();

            fields = d_input.readInt();

            if ((fields & 1) != 0) {
                r.section = d_input.readInt();
            }
            if ((fields & (1 << 1)) != 0) {
                r.type = Strings.Keywords.values()[d_input.readInt()];
            }
            if ((fields & (1 << 2)) != 0) {
                r.line = d_input.readInt();
            }
            if ((fields & (1 << 3)) != 0) {
                r.flags = d_input.readInt();
            }
            if ((fields & (1 << 4)) != 0) {
                u32tmp = d_input.readInt();
                if (u32tmp != 0) {
                    buffer = new byte[u32tmp];
                    d_input.readFully(buffer); // Equivalente a input.read(&cbuffers, u32tmp)
                    // Equivalente a ucnv_toUChars(conv, &grammar->mapping_prefix, 1, ...)
                    String decoded = new String(buffer, StandardCharsets.UTF_8);
                    if (!decoded.isEmpty()) {
                        r.setName(decoded.substring(0, CG3_BUFFER_SIZE - 1));
                    }
                }
            }
            if ((fields & (1 << 5)) != 0) {
                r.target = d_input.readInt();
            }
            if ((fields & (1 << 6)) != 0) {
                u32tmp = d_input.readInt();
                r.wordform = grammar.single_tags_list.get(u32tmp);
            }
            if ((fields & (1 << 7)) != 0) {
                r.varname = d_input.readInt();
            }
            if ((fields & (1 << 8)) != 0) {
                r.varvalue = d_input.readInt();
            }
            if ((fields & (1 << 9)) != 0) {
                u32tmp = d_input.readInt();
                int v = u32tmp;
                if ((u32tmp & (1 << 31)) != 0) {
                    u32tmp &= ~(1 << 31);
                    v = u32tmp;
                    v = -v;
                }
                r.sub_reading = v;
            }
            if ((fields & (1 << 10)) != 0) {
                r.childset1 = d_input.readInt();
            }
            if ((fields & (1 << 11)) != 0) {
                r.childset2 = d_input.readInt();
            }
            if ((fields & (1 << 12)) != 0) {
                u32tmp = d_input.readInt();
                r.maplist = grammar.sets_list.get(u32tmp);
            }
            if ((fields & (1 << 13)) != 0) {
                u32tmp = d_input.readInt();
                r.sublist = grammar.sets_list.get(u32tmp);
            }
            if ((fields & (1 << 14)) != 0) {
                r.number = d_input.readInt();
            }

            u32tmp = d_input.readInt();
            if (u32tmp != 0) {
                r.dep_target = contexts_list.get().get(u32tmp - 1);
            }

            int num_dep_tests = d_input.readInt();
            for (int j = 0; j < num_dep_tests; ++j) {
                u32tmp = d_input.readInt();
                ContextualTest t = contexts_list.get().get(u32tmp - 1);
                r.addContextualTest(t, r.dep_tests);
            }

            int num_tests = d_input.readInt();
            for (int j = 0; j < num_tests; ++j) {
                u32tmp = d_input.readInt();
                ContextualTest t = contexts_list.get().get(u32tmp - 1);
                r.addContextualTest(t, r.tests);
            }

            if (nrules != null) {
                // C++ uregex_setText(nrules, r->name.c_str(), SI32(r->name.size()), &status);
                //     if (!uregex_find(nrules, -1, &status)) {
                if (nrules.matcher(r.name).find()) {
                    r.type = K_IGNORE;
                }
            }
            if (nrules_inv != null) {
                // C++ uregex_setText(nrules_inv, r->name.c_str(), SI32(r->name.size()), &status);
                // if (uregex_find(nrules_inv, -1, &status)) {
                if (nrules.matcher(r.name).find()) {
                    r.type = K_IGNORE;
                }
            }
            grammar.rule_by_number.set(r.number, r);
        }

        // Bind the named templates to where they are used
        for (Map.Entry<ContextualTest, Long> it : deferred_tmpls.entrySet()) {
            it.getKey().tmpl = templates.get().get(it.getValue());
        }

        // Create the dummy set
        grammar.allocateDummySet();
        grammar.is_binary = false;
        return 0;
    }

    private ContextualTest readContextualTest_10043(InputStream input) throws IOException {
        ContextualTest t = grammar.allocateContextualTest();
        int u32tmp = 0;
        long tmpl = 0;

        DataInputStream d_input = new DataInputStream(input);
        int fields = d_input.readInt();

        if ((fields & 1) != 0) {
            t.hash = d_input.readInt();
        }
        if ((fields & (1 << 1)) != 0) {
            t.pos = d_input.readInt();
            if ((t.pos & POS_64BIT) != 0) {
                u32tmp = d_input.readInt();
                t.pos |= (long) u32tmp << 32;
            }
        }
        if ((fields & (1 << 2)) != 0) {
            t.offset = d_input.readInt();
        }
        if ((fields & (1 << 3)) != 0) {
            tmpl = d_input.readInt();
            // Guardamos el ID entero en un campo dedicado en lugar de forzar el puntero
            t.tmplIndex = u32tmp; // (O u32tmp si quieres replicar el comportamiento exacto del C++)
        }
        if ((fields & (1 << 4)) != 0) {
            t.target = d_input.readInt();
        }
        if ((fields & (1 << 5)) != 0) {
            t.line = d_input.readInt();
        }
        if ((fields & (1 << 6)) != 0) {
            t.relation = d_input.readInt();
        }
        if ((fields & (1 << 7)) != 0) {
            t.barrier = d_input.readInt();
        }
        if ((fields & (1 << 8)) != 0) {
            t.cbarrier = d_input.readInt();
        }
        if ((fields & (1 << 9)) != 0) {
            t.offset_sub = d_input.readInt();
        }
        if ((fields & (1 << 12)) != 0) {
            u32tmp = d_input.readInt();
            templates.get().put((long) u32tmp, t);
        }
        if ((fields & (1 << 10)) != 0) {
            int num_ors = d_input.readInt();
            for (int i = 0; i < num_ors; ++i) {
                u32tmp = d_input.readInt();
                ContextualTest to = contexts_list.get().get(u32tmp - 1);
                t.ors.addLast(to);
            }
        }
        if ((fields & (1 << 11)) != 0) {
            u32tmp = d_input.readInt();
            t.linked = contexts_list.get().get(u32tmp - 1);
        }

        if (tmpl != 0) {
            deferred_tmpls.put(t, tmpl);
        }
        return t;
    }

}
