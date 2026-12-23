package org.apertium.grammar;

import org.apertium.lttoolbox.Pair;
import org.apertium.lttoolbox.process.InputFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static java.lang.Math.*;
import static org.apache.commons.lang3.StringUtils.EMPTY;
import static org.apertium.grammar.Cohort.*;
import static org.apertium.grammar.ContextualTest.*;
import static org.apertium.grammar.ContextualTest.GSR_SPECIALS.GSR_ANY;
import static org.apertium.grammar.ContextualTest.POS_JUMP_POS.*;
import static org.apertium.grammar.GrammarApplicator.ST_RETVALS.*;
import static org.apertium.grammar.Inlines.*;
import static org.apertium.grammar.Options.OPTIONS.*;
import static org.apertium.grammar.Options.options;
import static org.apertium.grammar.ParserHelpers.parseTag;
import static org.apertium.grammar.Reading.alloc_reading;
import static org.apertium.grammar.Reading.free_reading;
import static org.apertium.grammar.SetGrammar.*;
import static org.apertium.grammar.SingleWindow.free_swindow;
import static org.apertium.grammar.Strings.*;
import static org.apertium.grammar.Strings.Keywords.*;
import static org.apertium.grammar.Tag.*;
import static org.apertium.grammar.TagTrie.trie_getTagList;
import static org.apertium.utils.MiscUtils.findAndReplace;
import static org.apertium.grammar.Tag.C_OPS.*;

/**
 * @author Joan Jerez Torres, ToBeIT
 * @serial GPL 3.0
 * Port to Java language
 */

public class GrammarApplicator {

    public static class TmplContext {
        Cohort min = null;
        Cohort max = null;
        List<ContextualTest> linked;
        boolean in_template = false;

        void clear(){
            min = null;
            max = null;
            linked.clear();
            in_template = false;
        }
    }

    static class dSMC_Context {
        ContextualTest test = null;
        Cohort deep = null;
        Cohort origin = null;
        long options = 0;
        boolean did_test = false;
        boolean matched_target = false;
        boolean matched_tests = false;
        boolean in_barrier = false;

        public dSMC_Context(ContextualTest test, Cohort deep, Cohort origin, long options){
            this.test = test;
            this.deep = deep;
            this.origin = origin;
            this.options = options;
        }

        public dSMC_Context(ContextualTest test, Cohort deep, Cohort origin, long options, boolean did_test,
                            boolean matched_target, boolean matched_tests, boolean in_barrier){
            this.test = test;
            this.deep = deep;
            this.origin = origin;
            this.options = options;
            this.did_test = did_test;
            this.matched_target = matched_target;
            this.matched_tests = matched_tests;
            this.in_barrier = in_barrier;
        }
    }

    static class ReadingSpec {
        Cohort cohort = null;
        Reading reading = null;
        Reading subreading = null;
    }

    public static class RuleContext {
        ReadingSpec target;
        List<Cohort> context;
        List<Cohort> dep_context;
        ReadingSpec attach_to;
        Cohort mark = null;
        Map<Long, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = new HashMap<Long, Map.Entry<Tag, TagTrie.TrieNodeT>>();
        Map<Long, SortedVector<Long>> unif_sets = new HashMap<>();
        int regexgrp_ct = 0;
        List<String> regexgrps;
        boolean is_with = false;
    }

    public boolean always_span = false;
    public boolean apply_mappings = true;
    public boolean apply_corrections = true;
    public boolean no_before_sections = false;
    public boolean no_sections = false;
    public boolean no_after_sections = false;
    public boolean trace = false;
    public boolean trace_name_only = false;
    public boolean trace_no_removed = false;
    public boolean trace_encl = false;
    public boolean allow_magic_readings = true;
    public boolean no_pass_origin = false;
    public boolean unsafe = false;
    public boolean ordered = false;
    public boolean show_end_tags = false;
    public boolean unicode_tags = false;
    public boolean unique_tags = false;
    public boolean dry_run = false;
    public boolean owns_grammar = false;
    public boolean input_eof = false;
    public boolean seen_barrier = false;
    public boolean is_conv = false;
    public boolean split_mappings = false;
    public boolean pipe_deleted = false;
    public boolean add_spacing = true;
    public boolean print_ids = false;

    public boolean dep_has_spanned = false;
    public int dep_delimit = 0;
    public boolean dep_absolute = false;
    public boolean dep_original = false;
    public boolean dep_block_loops = true;
    public boolean dep_block_crossing = false;

    public int num_windows = 2;
    public int soft_limit = 300;
    public int hard_limit = 500;
    public List<Long> sections = new ArrayList<>();
    public IntervalVector valid_rules = new IntervalVector();
    public IntervalVector trace_rules = new IntervalVector();
    public IntervalVector debug_rules = new IntervalVector();
    public static Map<Long, Long> variables = new HashMap<Long, Long>();
    public int verbosity_level = 0;
    public int debug_level = 0;
    public int section_max_count = 0;

    public boolean has_dep = false;
    boolean parse_dep = false;
    public long dep_highest_seen = 0;
    public Window gWindow = new Window(this);

    boolean has_relations = false;

    static Grammar grammar;
    Profiler profiler;

    String filebase = null;

    protected char[] span_pattern_latin;
    protected char[] span_pattern_utf;
    protected char[] ws = new char[]{' ', '\t', '0', 0};

    protected static int numLines = 0;
    protected int numWindows = 0;
    protected int numCohorts = 0;
    protected int numReadings = 0;

    protected boolean did_index = false;
    protected List<Pair<Integer, Integer>> dep_deep_seen = new ArrayList<>();

    protected int numsections = 0;
    protected Map<Integer, IntervalVector> runsections = new HashMap<>();
    protected Map<Integer, ExternalProcess> externals = new HashMap<>();

    List<Integer> ci_depths = new ArrayList<>();
    Map<Integer, CohortIterator> cohortIterators = new HashMap<>();
    Map<Integer, CohortIterator.TopologyLeftIter> topologyLeftIters = new HashMap<>();
    Map<Integer, CohortIterator.TopologyRightIter> topologyRightIters = new HashMap<>();
    Map<Integer, CohortIterator.DepParentIter> depParentIters = new HashMap<>();
    Map<Integer, CohortIterator.DepDescendentIter> depDescendentIters = new HashMap<>();
    Map<Integer, CohortIterator.DepAncestorIter> depAncestorIters = new HashMap<>();

    protected static int match_single = 0;
    protected int match_comp = 0;
    protected static int match_sub = 0;
    protected int begintag = 0;
    protected long endtag = 0;
    protected int substtag = 0;
    protected Tag tag_begin = null, tag_end = null, tag_subst = null;
    protected static long par_left_tag = 0;
    protected static long par_right_tag = 0;
    protected static int par_left_pos = 0;
    protected static int par_right_pos = 0;
    protected boolean did_final_enclosure = false;
    protected int mprefix_key = 0, mprefix_value = 0;

    protected TmplContext tmpl_cntx;

    protected List<String> regexgrps_store;
    protected Map<Integer,Integer> regexgrps_z = new HashMap<>();
    protected Map<Integer, String> regexgrps_c = new HashMap<>();
    protected static int same_basic = 0;
    protected static Cohort rule_target = null;
    protected Cohort context_target = null;
    protected Cohort merge_with = null;
    protected static Rule current_rule = null;
    protected static List<RuleContext> context_stack;
    protected List<SortedVector<Cohort>> cohortsets = new ArrayList<>();
    protected List<Integer> rocits;

    protected Map<Integer, Reading> readings_plain;
    protected List<Pattern> text_delimiters;

    protected Map<Integer,Map<Integer, Object>> unif_tags_rs = new HashMap<>();
    protected List<Map<Integer, Object>> unif_tags_store = new ArrayList<>();

    protected Map<Integer, Map<Integer, List<Integer>>> unif_sets_rs = new HashMap<>();
    protected List<Map<Integer, List<Integer>>> unif_sets_store = new ArrayList<>();
    protected static long unif_last_wordform = 0;
    protected static long unif_last_baseform = 0;
    protected static long unif_last_textual = 0;
    protected Map<Integer, Integer> rule_hits;

    protected static ScopedStack<List<Tag>> ss_taglist = new ScopedStack<>(ArrayList::new, List::clear);
    protected static ScopedStack<Map<Long, Map.Entry<Tag, TagTrie.TrieNodeT>>> ss_utags = new ScopedStack<>(HashMap::new, Map::clear);
    protected static ScopedStack<Map<Long, SortedVector<Long>>> ss_usets = new ScopedStack<>(HashMap::new, Map::clear);
    protected static ScopedStack<SortedVector<Long>> ss_u32sv = new ScopedStack<>(SortedVector::new, SortedVector::clear);

    protected static Set<Long> index_regexp_yes = new HashSet<>();
    protected static Set<Long> index_regexp_no = new HashSet<>();
    protected static Set<Long> index_icase_yes = new HashSet<>();
    protected static Set<Long> index_icase_no = new HashSet<>();
    protected static List<Long> index_readingSet_yes = new ArrayList<Long>();
    protected static List<Long> index_readingSet_no = new ArrayList<Long>();
    protected Set<Integer> index_ruleCohort_no = new HashSet<>();

    // set these to false to break the 2 loops in runSingleRule()
    protected boolean reset_cohorts_for_loop = false;
    protected boolean finish_reading_loop = true;
    protected boolean finish_cohort_loop = true;
    protected boolean in_nested = false;
    protected int used_regex = 0;

    protected static class ST_RETVALS {
        static int TRV_BREAK         = 1;
        static int TRV_BARRIER       = (1 <<  1);
        static int TRV_BREAK_DEFAULT = (1 <<  2);
    }

    Deque<Reading> subs_any = new ArrayDeque<>();

    /* GrammarApplicator.cpp */

    public GrammarApplicator(PrintStream err) {
        Window gWindow = new Window(this);
    }

    void resetIndexes() {
        for (Long sv : index_readingSet_yes) {
            index_readingSet_yes.remove(sv);
        }
        for (Long sv : index_readingSet_no) {
            index_readingSet_no.remove(sv);
        }
        index_regexp_yes.clear();
        index_regexp_no.clear();
        index_icase_yes.clear();
        index_icase_no.clear();
    }

    public void setGrammar(Grammar res) {
        grammar = res;

        Tag tag_begin = addTag(STR_BEGINTAG);
        Tag tag_end = addTag(STR_ENDTAG);
        Tag tag_subst = addTag(STR_DUMMY);
        long begintag = tag_begin.hash;
        long endtag = tag_end.hash;
        long substtag = tag_subst.hash;

        char mp = grammar.mapping_prefix;
        long mprefix_key = addTag("_MPREFIX").hash;
        long mprefix_value = addTag(String.valueOf(mp)).hash;

        index_readingSet_yes = new ArrayList<>(grammar.sets_list.size());
        index_readingSet_no = new ArrayList<>(grammar.sets_list.size());

        if (res.text_delimiters != null) {
            List<Tag> theTags = new ArrayList<>();
            trie_getTagList(res.text_delimiters.trie, theTags);
            trie_getTagList(res.text_delimiters.trie_special, theTags);
            for (Tag t : theTags) {
                int flags = (t.type == T_CASE_INSENSITIVE) ? Pattern.CASE_INSENSITIVE : 0;
                try{
                    Pattern p = Pattern.compile(t.tag.toString(),  flags);
                    text_delimiters.addLast(p);
                }
                catch (PatternSyntaxException pse){
                    System.err.println("Error: uregex_open returned " + pse.getDescription() + " trying to parse pattern "+ t.tag +  "- cannot continue!\n");
                    System.exit(1);
                }
            }
        }
    }

    void setTextDelimiter(List<Character> rx) {
        text_delimiters.clear();

        if (rx.isEmpty()) {
            return;
        }

        boolean icase = false;
        if (rx.size() >= 3 && rx.getFirst() == '/') {
            rx.removeFirst();
            while (rx.getLast() == '/' || rx.getLast() == 'r' || rx.getLast() == 'i') {
                if (rx.getLast() == 'i') {
                    icase = true;
                }
                else if (rx.getLast() == '/') {
                    rx.removeLast();
                    break;
                }
                rx.removeLast();
            }
        }

        int flags = icase ? Pattern.CASE_INSENSITIVE : 0;
        StringBuilder regex = new StringBuilder();
        for (int i=0; i<rx.size(); i++) {
            regex.setCharAt(i, rx.get(i));
        }
        // C++ uregex_open(rx.data(), SI32(rx.size()), flags, &pe, &status));
        try{
            text_delimiters.addLast(Pattern.compile(String.valueOf(regex),flags));
        }
        catch (PatternSyntaxException pse){
            System.err.printf("Error: uregex_open returned %s trying to parse pattern %S - cannot continue!\n", pse.getMessage(), regex);
            System.exit(1);
        }
    }

    public void index(){
        if (!add_spacing) {
            ws[2] = '\n';
        }
        if (did_index) {
            return;
        }

        if (grammar.ordered) {
            ordered = true;
        }
        if (grammar.has_dep || dep_delimit != 0) {
            parse_dep = true;
        }

        IntervalVector m;
        if (!grammar.before_sections.isEmpty()) {
            m = runsections.get(-1);
            for (Rule r : grammar.before_sections) {
                m.insert(r.number);
            }
        }

        if (!grammar.after_sections.isEmpty()) {
            m = runsections.get(-2);
            for (Rule r : grammar.after_sections) {
                m.insert(r.number);
            }
        }

        if (!grammar.null_section.isEmpty()) {
            m = runsections.get(-3);
            for (Rule r : grammar.null_section) {
                m.insert(r.number);
            }
        }

        if (sections.isEmpty()) {
            int smax = grammar.sections.size();
            for (int i = 0; i < smax; ++i) {
                for (Rule r : grammar.rules) {
                    if (r.section < 0 || r.section > i) {
                        continue;
                    }
                    m = runsections.get(i);
                    m.insert(r.number);
                }
            }
        }
        else {
            long numsections = sections.size();
            for (int n = 0; n < numsections; ++n) {
                for (int e = 0; e <= n; ++e) {
                    for (Rule r : grammar.rules) {
                        if (r.section != (sections.get(e) - 1)) {
                            continue;
                        }
                        m = runsections.get(n);
                        m.insert(r.number);
                    }
                }
            }
        }

        if (!valid_rules.empty()) {
            IntervalVector vr = new IntervalVector();
            for (Rule iter : grammar.rule_by_number) {
                if (valid_rules.contains(iter.line)) {
                    vr.pushBack(iter.number);
                }
            }
            valid_rules = vr;
        }

        final char[] local_utf_pattern = { ' ', '#', '%', 'u', '%', '0', '?', 'u', '→', '%', 'u', '%', '0', '?', 'u', 0 };
        final char[] local_latin_pattern = { ' ', '#', '%', 'u', '%', '0', '?', 'u', '-', '>', '%', 'u', '%', '0', '?', 'u', 0 };

        span_pattern_utf = local_utf_pattern;
        span_pattern_latin = local_latin_pattern;

        int w = (int) floor(log10(hard_limit)) + 1;
        span_pattern_utf[6] = span_pattern_utf[13] = (char) ('0' + w);
        span_pattern_latin[6] = span_pattern_latin[14] = (char) ('0' + w);
        did_index = true;
    }

    public Tag addTag(Tag tag){
        long hash = tag.rehash();
        int seed = 0;
        for (; seed < 10000; ++seed) {
            long ih = hash + seed;
            if (grammar.single_tags.containsKey(ih)) {
                Tag t = grammar.single_tags.get(ih);
                if (t == tag) {
                    return tag;
                }
                if (t.tag == tag.tag) {
                    hash += seed;
                    break;
                }
            }
            else {
                if (seed != 0 && verbosity_level > 0) {
                    System.err.printf("Warning: Tag %S got hash seed %d.\n", tag.tag, seed);
                    System.err.flush();
                }
                tag.seed = seed;
                hash = tag.rehash();
                grammar.single_tags.put(hash, tag);
                break;
            }
        }
        return grammar.single_tags.get(hash);
    }

    public Tag addTag(String tag){
        return addTag(tag, 0);
    }

    public Tag addTag(String txt, int type) {
        long thash = hash_value(txt);
        for (Map.Entry<Long, Tag> iter_tag : grammar.single_tags.entrySet()) {
            if ((grammar.single_tags.containsKey(thash)) && !iter_tag.getValue().empty() && iter_tag.getValue().toString().equals(txt)) {
                return iter_tag.getValue();
            }
        }

        Tag tag;
        if ((type & T_VARSTRING) != 0) {
            tag = parseTag(txt, 0, this, (type & T_PRESERVE_ESC) == 0);
        } else {
            tag = new Tag();
            tag.parseTagRaw(txt.toCharArray(), grammar);
            tag = addTag(tag);
        }

        boolean reflow = false;
        if (((tag.type & T_REGEXP) != 0) && is_not_textual(tag.tag.toString())) {
            if (grammar.regex_tags.add(tag.regexp)) {
                for (Map.Entry<Long, Tag> titer : grammar.single_tags.entrySet()) {
                    if ((titer.getValue().type & T_TEXTUAL) != 0) {
                        continue;
                    }
                    for (Pattern iter : grammar.regex_tags) {
                        // C++ uregex_setText(iter, titer.second.tag.data(), SI32(titer.second.tag.size()), &status);
                        if (iter.matcher(titer.getValue().tag).find()) {
                            titer.getValue().type |= T_TEXTUAL;
                            reflow = true;
                        }
                    }
                }
            }
        }

        if (((tag.type & T_CASE_INSENSITIVE) != 0) && is_not_textual(tag.tag.toString())) {
            if (grammar.icase_tags.insert(tag).inserted()) {
                for (Map.Entry<Long, Tag> titer : grammar.single_tags.entrySet()){
                    if ((titer.getValue().type & T_TEXTUAL)!=0){
                        continue;
                    }
                    for (Tag iter : grammar.icase_tags.get()) {
                        if (titer.getValue().toString().contentEquals(iter.tag)){
                            titer.getValue().type |= T_TEXTUAL;
                            reflow = true;
                        }
                    }
                }
            }
        }
        if (reflow) {
            reflowTextuals();
        }
        return tag;
    }

    void printPlainTextLine(StringBuilder blank, PrintStream output) {
        output.printf("%S", blank);
    }

    void printTrace(PrintStream output, int hit_by) {
        if (hit_by < grammar.rule_by_number.size()) {
            Rule r = grammar.rule_by_number.get(hit_by);

            output.printf("%S", keywords[r.type.ordinal()]);
            if (r.type == K_ADDRELATION || r.type == K_SETRELATION || r.type == K_REMRELATION ||
                    r.type == K_ADDRELATIONS || r.type == K_SETRELATIONS || r.type == K_REMRELATIONS) {
                output.printf("(%S", r.maplist.getNonEmpty().firstKey().tag);
                if (r.type == K_ADDRELATIONS || r.type == K_SETRELATIONS || r.type == K_REMRELATIONS) {
                    output.printf(",%S", r.sublist.getNonEmpty().firstKey().tag);
                }
                output.print(")");
            }
            if (!trace_name_only || r.name.isEmpty()) {
                output.printf(":%d", r.line);
            }
            if (!r.name.isEmpty()) {
                output.write(':');
                output.printf("%S", r.name);
            }
        }
        else {
            int pass = Integer.MAX_VALUE - (hit_by);
            output.printf("ENCL:%d", pass);
        }

    }

    public void setOptions() {

        boolean needs_del = false;

        if (options[ALWAYS_SPAN.ordinal()].doesOccur) {
            always_span = true;
        }
        if (options[UNICODE_TAGS.ordinal()].doesOccur) {
            unicode_tags = true;
        }
        if (options[UNIQUE_TAGS.ordinal()].doesOccur) {
            unique_tags = true;
        }
        if (options[NOMAPPINGS.ordinal()].doesOccur) {
            apply_mappings = false;
        }
        if (options[NOCORRECTIONS.ordinal()].doesOccur) {
            apply_corrections = false;
        }
        if (options[NOBEFORESECTIONS.ordinal()].doesOccur) {
            no_before_sections = true;
        }
        if (options[NOSECTIONS.ordinal()].doesOccur) {
            no_sections = true;
        }
        if (options[NOAFTERSECTIONS.ordinal()].doesOccur) {
            no_after_sections = true;
        }
        if (options[UNSAFE.ordinal()].doesOccur) {
            unsafe = true;
        }
        if (options[ORDERED.ordinal()].doesOccur) {
            ordered = true;
        }
        if (options[TRACE.ordinal()].doesOccur) {
            trace = true;
            if (!options[TRACE.ordinal()].value.isEmpty()) {
                Inlines.GAppSetOpts_ranged(options[TRACE.ordinal()].value, trace_rules, false);
            }
        }
        if (options[TRACE_NAME_ONLY.ordinal()].doesOccur) {
            trace = true;
            trace_name_only = true;
        }
        if (options[TRACE_NO_REMOVED.ordinal()].doesOccur) {
            trace = true;
            trace_no_removed = true;
        }
        if (options[TRACE_ENCL.ordinal()].doesOccur) {
            trace = true;
            trace_encl = true;
        }
        if (options[PIPE_DELETED.ordinal()].doesOccur) {
            pipe_deleted = true;
        }
        if (options[DRYRUN.ordinal()].doesOccur) {
            dry_run = true;
        }
        if (options[SINGLERUN.ordinal()].doesOccur) {
            section_max_count = 1;
        }
        if (options[MAXRUNS.ordinal()].doesOccur) {
            section_max_count = Integer.parseInt(options[MAXRUNS.ordinal()].value);
        }
        if (options[SECTIONS.ordinal()].doesOccur) {
            GAppSetOpts_ranged(options[SECTIONS.ordinal()].value, new IntervalVector(sections));
        }
        if (options[RULES.ordinal()].doesOccur) {
            GAppSetOpts_ranged(options[RULES.ordinal()].value, valid_rules);
        }
        if (options[RULE.ordinal()].doesOccur) {
            if (options[RULE.ordinal()].value.charAt(0) >= '0' && options[RULE.ordinal()].value.charAt(0) <= '9') {
                valid_rules.pushBack(Integer.parseInt(options[RULE.ordinal()].value));
            }
            else {
                for (Rule rule : grammar.rule_by_number) {
                    if (Objects.equals(rule.name, options[RULE.ordinal()].value)) {
                        valid_rules.pushBack(rule.number);
                    }
                }
            }
        }
        if (options[DEBUG_RULES.ordinal()].doesOccur) {
            GAppSetOpts_ranged(options[DEBUG_RULES.ordinal()].value, debug_rules, false);
        }
        if (options[VERBOSE.ordinal()].doesOccur) {
            if (!options[VERBOSE.ordinal()].value.isEmpty()) {
                verbosity_level = Integer.parseInt(options[VERBOSE.ordinal()].value);
            }
            else {
                verbosity_level = 1;
            }
        }
        if (options[DODEBUG.ordinal()].doesOccur) {
            if (!options[DODEBUG.ordinal()].value.isEmpty()) {
                debug_level = Integer.parseInt(options[DODEBUG.ordinal()].value);
            }
            else {
                debug_level = 1;
            }
            System.err.println("Debug level set to " + debug_level);
        }
        if (options[PRINT_IDS.ordinal()].doesOccur) {
            print_ids = true;
        }
        if (options[PRINT_DEP.ordinal()].doesOccur) {
            has_dep = true;
        }
        if (options[NUM_WINDOWS.ordinal()].doesOccur) {
            num_windows = Integer.parseInt(options[NUM_WINDOWS.ordinal()].value);
        }
        if (options[SOFT_LIMIT.ordinal()].doesOccur) {
            soft_limit = Integer.parseInt(options[SOFT_LIMIT.ordinal()].value);
        }
        if (options[HARD_LIMIT.ordinal()].doesOccur) {
            hard_limit = Integer.parseInt(options[HARD_LIMIT.ordinal()].value);
        }
        if (options[TEXT_DELIMIT.ordinal()].doesOccur) {
            String rx = STR_TEXTDELIM_DEFAULT;
            if (!options[TEXT_DELIMIT.ordinal()].value.isEmpty()) {
                rx = options[TEXT_DELIMIT.ordinal()].value;
            }
            List<Character> rx2 = new ArrayList<>();
            rx.chars().forEach(c -> rx2.add((char) c));
            setTextDelimiter(rx2);
        }
        if (options[DEP_DELIMIT.ordinal()].doesOccur) {
            if (!options[DEP_DELIMIT.ordinal()].value.isEmpty()) {
                dep_delimit = Integer.parseInt(options[DEP_DELIMIT.ordinal()].value);
            }
            else {
                dep_delimit = 10;
            }
            parse_dep = true;
        }
        if (options[DEP_ABSOLUTE.ordinal()].doesOccur) {
            dep_absolute = true;
        }
        if (options[DEP_ORIGINAL.ordinal()].doesOccur) {
            dep_original = true;
        }
        if (options[DEP_ALLOW_LOOPS.ordinal()].doesOccur) {
            dep_block_loops = false;
        }
        if (options[DEP_BLOCK_CROSSING.ordinal()].doesOccur) {
            dep_block_crossing = true;
        }
        if (options[MAGIC_READINGS.ordinal()].doesOccur) {
            allow_magic_readings = false;
        }
        if (options[NO_PASS_ORIGIN.ordinal()].doesOccur) {
            no_pass_origin = true;
        }
        if (options[SPLIT_MAPPINGS.ordinal()].doesOccur) {
            split_mappings = true;
        }
        if (options[SHOW_END_TAGS.ordinal()].doesOccur) {
            show_end_tags = true;
        }
        if (options[NO_BREAK.ordinal()].doesOccur) {
            add_spacing = false;
        }
    }

    /* GrammarApplicator_context.cpp */

    static ReadingSpec get_attach_to() {
        if (context_stack.isEmpty()) {
            return new ReadingSpec();
        }
        else {
            return context_stack.getLast().attach_to;
        }
    }

    static Cohort get_mark() {
        if (context_stack.isEmpty()) return null;
        else return context_stack.getLast().mark;
    }

    ReadingSpec get_apply_to() {
        if (context_stack.isEmpty()) {
            return new ReadingSpec();
        }
        else if (context_stack.getLast().attach_to.cohort != null) {
            return context_stack.getLast().attach_to;
        }
        else {
            return context_stack.getLast().target;
        }
    }

    void set_attach_to(Reading reading, Reading subreading) {
        if (!context_stack.isEmpty()) {
            ReadingSpec spec = context_stack.getLast().attach_to;
            spec.cohort = reading.parent;
            spec.reading = reading;
            spec.subreading = subreading;
        }
    }

    void set_mark(Cohort cohort) {
        if (!context_stack.isEmpty()) {
            context_stack.getLast().mark = cohort;
        }
    }

    static boolean check_not_unif_tags(Long set, Map.Entry<Tag, TagTrie.TrieNodeT> val) {
        if (context_stack.isEmpty()) return true;
        Map<Long, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = context_stack.getLast().unif_tags;
        Map.Entry<Tag, TagTrie.TrieNodeT> it = unif_tags.get(set);
        if (it != null) {
            return it != val;
        }
        unif_tags.put(set, null);
        return false;
    }

    /* GrammarApplicator_matchSet.cpp */

    private static int captureRegex(Matcher matcher, int regexgrpCt, List<String> regexgrps) {
        int gc = matcher.groupCount();
        for (int i = 1; i <= gc; i++) {
            String captured = matcher.group(i);
            // Si un grupo opcional no coincidió, matcher.group(i) devuelve null;
            // en ICU devuelve una cadena vacía, así que lo normalizamos:
            String value = (captured != null) ? captured : "";

            if (regexgrpCt < regexgrps.size()) {
                regexgrps.set(regexgrpCt, value);
            } else {
                regexgrps.add(value);
            }
            regexgrpCt++;
        }
        return regexgrpCt;
    }

    private static long test_tag_numerical(Reading reading, Tag tag, Tag itag) {
        long match = 0;
        if (tag.comparison_hash == itag.comparison_hash) {
            double compval = tag.comparison_val;
            if ((tag.type & T_NUMERIC_MATH) != 0 && tag.comparison_offset != 0) {
                MathParser mp = new MathParser(reading.parent.getMin(tag.comparison_hash), reading.parent.getMax(tag.comparison_hash));
                StringBuilder exp = tag.tag;
                exp = new StringBuilder(exp.substring(tag.comparison_offset, exp.length() - 1));
                compval = mp.eval(exp.toString());
            }
            else if (compval <= NUMERIC_MIN) {
                compval = reading.parent.getMin(tag.comparison_hash);
            }
            else if (compval >= NUMERIC_MAX) {
                compval = reading.parent.getMax(tag.comparison_hash);
            }

            if (tag.comparison_op == OP_EQUALS && itag.comparison_op == OP_EQUALS && compval == itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_NOTEQUALS && itag.comparison_op == OP_EQUALS && compval != itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_EQUALS && itag.comparison_op == OP_NOTEQUALS && compval != itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_NOTEQUALS && itag.comparison_op == OP_NOTEQUALS && compval == itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_EQUALS && itag.comparison_op == OP_LESSTHAN && compval < itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_EQUALS && itag.comparison_op == OP_LESSEQUALS && compval <= itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_EQUALS && itag.comparison_op == OP_GREATERTHAN && compval > itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_EQUALS && itag.comparison_op == OP_GREATEREQUALS && compval >= itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_NOTEQUALS && itag.comparison_op == OP_LESSTHAN) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_NOTEQUALS && itag.comparison_op == OP_LESSEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_NOTEQUALS && itag.comparison_op == OP_GREATERTHAN) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_NOTEQUALS && itag.comparison_op == OP_GREATEREQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSTHAN && itag.comparison_op == OP_NOTEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSEQUALS && itag.comparison_op == OP_NOTEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATERTHAN && itag.comparison_op == OP_NOTEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATEREQUALS && itag.comparison_op == OP_NOTEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSTHAN && itag.comparison_op == OP_EQUALS && compval > itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSEQUALS && itag.comparison_op == OP_EQUALS && compval >= itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSTHAN && itag.comparison_op == OP_LESSTHAN) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSEQUALS && itag.comparison_op == OP_LESSEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSEQUALS && itag.comparison_op == OP_LESSTHAN) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSTHAN && itag.comparison_op == OP_LESSEQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSTHAN && itag.comparison_op == OP_GREATERTHAN && compval > itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSTHAN && itag.comparison_op == OP_GREATEREQUALS && compval > itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSEQUALS && itag.comparison_op == OP_GREATERTHAN && compval > itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_LESSEQUALS && itag.comparison_op == OP_GREATEREQUALS && compval >= itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATERTHAN && itag.comparison_op == OP_EQUALS && compval < itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATEREQUALS && itag.comparison_op == OP_EQUALS && compval <= itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATERTHAN && itag.comparison_op == OP_GREATERTHAN) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATEREQUALS && itag.comparison_op == OP_GREATEREQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATEREQUALS && itag.comparison_op == OP_GREATERTHAN) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATERTHAN && itag.comparison_op == OP_GREATEREQUALS) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATERTHAN && itag.comparison_op == OP_LESSTHAN && compval < itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATERTHAN && itag.comparison_op == OP_LESSEQUALS && compval < itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATEREQUALS && itag.comparison_op == OP_LESSTHAN && compval < itag.comparison_val) {
                match = itag.hash;
            }
            else if (tag.comparison_op == OP_GREATEREQUALS && itag.comparison_op == OP_LESSEQUALS && compval <= itag.comparison_val) {
                match = itag.hash;
            }
        }
        return match;
    }

    private static long doesTagMatchRegexp(Long test, Tag tag){
        return doesTagMatchRegexp(test, tag, false);
    }

    /**
     * Tests whether a given input tag matches a given tag's stored regular expression.
     *
     * @param test The tag to be tested
     * @param tag  The tag to test against; only uses the hash and regexp members
     */
    private static long doesTagMatchRegexp(Long test, Tag tag, boolean bypass_index) {

        int gc = tag.regexp.namedGroups().size();
        long match = 0;
        long ih = (tag.hash << 32) | test;
        /* if (!bypass_index && index_regexp_no.contains(ih)) {
        } */
        if (!bypass_index && gc == 0 && !index_regexp_no.contains(ih) && index_regexp_yes.contains(ih)) {
            match = test;
        }
        else {
            Tag itag = grammar.single_tags.get(test);
            Matcher tagMatcher = null;
            try{
                tagMatcher = tag.regexp.matcher(itag.tag);
            } catch (Exception e) {
                System.err.printf("Error: uregex_setText(MatchTag) returned %s for tag %S before input line %d - cannot continue!\n", e.getMessage(), tag.tag, numLines);
                System.exit(1);
            }
            // C++ uregex_setText(tag.regexp, itag.tag.data(), SI32(itag.tag.size()), &status);
            try {
                if (tagMatcher.find()) {
                    match = itag.hash;
                }
            } catch (Exception e) {
                System.err.printf("Error: uregex_find(MatchTag) returned %s for tag %S before input line %d - cannot continue!\n", e.getMessage(), tag.tag, numLines);
                System.exit(1);
            }
            if (match != 0) {
                if (gc > 0 && !context_stack.isEmpty() && context_stack.getLast().regexgrps != null) {
                    captureRegex(tagMatcher, context_stack.getLast().regexgrp_ct, context_stack.getLast().regexgrps);
                }
                else {
                    index_regexp_yes.add(ih);
                }
            }
            else {
                index_regexp_no.add(ih);
            }
        }
        return match;
    }

    private static long doesTagMatchIcase(Long test, Tag tag){
        return doesTagMatchIcase(test, tag, false);
    }

    private static long doesTagMatchIcase(Long test, Tag tag, boolean bypass_index) {
        long match = 0;
        long ih = ((long)(tag.hash) << 32) | test;

        if (!bypass_index && !index_icase_no.contains(ih) && index_icase_yes.contains(ih)) {
            match = test;
        }
        else {
		    Tag itag = grammar.single_tags.get(test);
            if (tag.tag.compareTo(itag.tag) != 0) {
                match = itag.hash;
            }
            if (match != 0) {
                index_icase_yes.add(ih);
            }
            else {
                index_icase_no.add(ih);
            }
        }
        return match;
    }

    // ToDo: Remove for real ordered mode
    private static long doesRegexpMatchLine(Reading reading, Tag tag, boolean bypass_index) {
        int gc = tag.regexp.namedGroups().size();
        long match = 0;
        long ih = (reading.tags_string_hash << 32) | tag.hash;
        // if (!bypass_index && index_regexp_no.contains(ih)) {
        // }
        if (!bypass_index && gc == 0 && !index_regexp_no.contains(ih) && index_regexp_yes.contains(ih)) {
            match = reading.tags_string_hash;
        }
        else {
            // C++ uregex_setText(tag.regexp, reading.tags_string.data(), SI32(reading.tags_string.size()), &status);
            Matcher tagMatcher = null;
            try{
                tagMatcher = tag.regexp.matcher(reading.tags_string);
            } catch (Exception e) {
                System.err.printf("Error: uregex_setText(MatchLine) returned %s for tag %S before input line %d - cannot continue!\n", e.getMessage(), tag.tag, numLines);
                System.exit(1);
            }
            try{
                if(tagMatcher.find()){
                    match = reading.tags_string_hash;
                }
            } catch (Exception e) {
                System.err.printf("Error: uregex_find(MatchLine) returned %s for tag %S before input line %d - cannot continue!\n", e.getMessage(), tag.tag, numLines);
                System.exit(1);
            }

            if (match != 0) {
                // ToDo: Allow regex captures from dependency target contexts without any captures in normal target contexts
                if (gc > 0 && !context_stack.isEmpty() && context_stack.getLast().regexgrps != null) {
                    captureRegex(tagMatcher, context_stack.getLast().regexgrp_ct, context_stack.getLast().regexgrps);
                }
                else {
                    index_regexp_yes.add(ih);
                }
            }
            else {
                index_regexp_no.add(ih);
            }
        }
        return match;
    }

    /**
     * Tests whether a given reading matches a given tag's stored regular expression.
     *
     * @param reading The reading to test
     * @param tag     The tag to test against; only uses the hash and regexp members
     */
    private static long doesRegexpMatchReading(Reading reading, Tag tag, boolean bypass_index) {
        long match = 0;

        // ToDo: Remove for real ordered mode
        if ((tag.type & T_REGEXP_LINE) != 0) {
            return doesRegexpMatchLine(reading, tag, bypass_index);
        }

        // Grammar::reindex() will do a one-time pass to mark any potential matching tag as T_TEXTUAL
        for (Long mter : reading.tags_textual.get()) {
            match = doesTagMatchRegexp(mter, tag, bypass_index);
            if (match != 0) {
                break;
            }
        }

        return match;
    }

    Map<Long, Long> vars_new(Reading reading, Tag tag){
        if (reading.parent.parent == gWindow.current || (tag.type & T_LOCAL_VARIABLE) == 0) {
            return variables;
        }
        return reading.parent.parent.variables_set;
    }

    /**
     * Tests whether a given reading matches a given tag.
     * In the <a href="https://edu.visl.dk/cg3_performance.html">test data</a>, this function is executed 1058428 times,
     * of which 827259 are treated as raw tags.
     *
     * @param reading   The reading to test
     * @param tag       The tag to test against
     * @param unif_mode Used to signal that a parent set was a $$unified set
     */

    long doesTagMatchReading(Reading reading, Tag tag, boolean unif_mode) {
        return doesTagMatchReading(reading, tag, unif_mode, false);
    }

    long doesTagMatchReading(Reading reading, Tag tag, boolean unif_mode, boolean bypass_index) {
        long retval = 0;
        long match = 0;

        if ((tag.type & T_SPECIAL) == 0 || (tag.type & T_FAILFAST) !=0) {
            int itf, ite = -1;
            boolean raw_in = reading.tags_plain_bloom.matches(tag.hash);
            if ((tag.type & T_FAILFAST) != 0) {
                itf = reading.tags_plain.find(tag.plain_hash);
                raw_in = (itf != ite);
            } else if (raw_in) {
                itf = reading.tags_plain.find(tag.hash);
                raw_in = (itf != ite);
            }
            if (raw_in) {
                match = tag.hash;
            }
        } else if ((tag.type & T_SET) != 0) {
            long sh = hash_value(tag.tag.toString());
            sh = grammar.sets_by_name.get(sh);
            match = doesSetMatchReading(reading, sh, bypass_index, unif_mode) ? 1 : 0;
        } else if ((tag.type & T_VARSTRING) != 0) {
            Tag nt = generateVarstringTag(tag);
            match = doesTagMatchReading(reading, nt, unif_mode, bypass_index);
        } else if ((tag.type & T_META) != 0) {
            if (tag.regexp != null && !reading.parent.text.isEmpty()){
                // C++ uregex_setText(tag.regexp, reading.parent.text.data(), SI32(reading.parent.text.size()), &status);
                Matcher tagMatcher = tag.regexp.matcher(reading.parent.text);
                if (tagMatcher.find()) {
                    match = tag.hash;
                }
                if (match != 0) {
                    int gc = tagMatcher.groupCount();
                    if (gc > 0 && !context_stack.isEmpty() && context_stack.getLast().regexgrps != null) {
                        captureRegex(tagMatcher, context_stack.getLast().regexgrp_ct, context_stack.getLast().regexgrps);
                    }
                }
            }
        } else if (tag.regexp != null) {
            match = doesRegexpMatchReading(reading, tag, bypass_index);
        } else if ((tag.type & T_CASE_INSENSITIVE) != 0) {
            for (Long mter : reading.tags_textual.get()) {
                match = doesTagMatchIcase(mter, tag, bypass_index);
                if (match != 0) {
                    break;
                }
            }
        } else if ((tag.type & T_REGEXP_ANY) != 0) {
            if ((tag.type & T_BASEFORM) != 0) {
                match = reading.baseform;
                if (unif_mode) {
                    if (unif_last_baseform != 0) {
                        if (unif_last_baseform != reading.baseform) {
                            match = 0;
                        }
                    } else {
                        unif_last_baseform = reading.baseform;
                    }
                }
            } else if ((tag.type & T_WORDFORM) != 0) {
                match = reading.parent.wordform.hash;
                if (unif_mode) {
                    if (unif_last_wordform != 0) {
                        if (unif_last_wordform != reading.parent.wordform.hash){
                            match = 0;
                        }
                    } else {
                        unif_last_wordform = reading.parent.wordform.hash;
                    }
                }
            } else {
                for (Long mter : reading.tags_textual.get()) {
                    Tag itag = grammar.single_tags.get(mter);
                    if (((itag.type & (T_BASEFORM | T_WORDFORM))) == 0) {
                        match = itag.hash;
                        if (unif_mode) {
                            if (unif_last_textual != -1) {
                                if (unif_last_textual != mter) {
                                    match = 0;
                                }
                            } else {
                                unif_last_textual = mter;
                            }
                        }
                    }
                    if (match != 0) {
                        break;
                    }
                }
            }
        } else if ((tag.type & T_NUMERICAL) != 0) {
            for (Map.Entry<Long, Tag> mter : reading.tags_numerical.entrySet()){
                Tag itag = mter.getValue();
                long rv = test_tag_numerical(reading, tag, itag);
                if (rv != 0) {
                    match = rv;
                }
            }
        } else if ((tag.type & (T_VARIABLE | T_LOCAL_VARIABLE)) !=0) {
            Tag key = grammar.single_tags.get(tag.comparison_hash);
            if (key != null) {
                Map<Long, Long> vars = vars_new(reading, tag);
                Map.Entry<Long, Long> foundEntry = null;
                if ((key.type & T_REGEXP) != 0) {
                    for (Map.Entry<Long, Long> kv : vars.entrySet()) {
                        if (doesTagMatchRegexp(kv.getKey(), key, bypass_index) != 0) {
                            foundEntry = kv;
                            break;
                        }
                    }
                    /* C++ it = std::find_if (it, vars.end(), [&](auto & kv) {
                    return doesTagMatchRegexp(kv.first, key, bypass_index);
                    }); */
                } else if ((key.type & T_CASE_INSENSITIVE) != 0) {
                    for (Map.Entry<Long, Long> kv : vars.entrySet()) {
                        if (doesTagMatchIcase(kv.getKey(), key, bypass_index) != 0) {
                            foundEntry = kv;
                            break;
                        }
                    }
                    /* C++ it = std::find_if (it, vars.end(), [&](auto & kv) {
                    return doesTagMatchIcase(kv.first, key, bypass_index);
                    }); */
                } else {
                    foundEntry = Map.entry(tag.comparison_hash, vars.get(tag.comparison_hash));
                }
                if (foundEntry != null) {
                    if (tag.variable_hash == 0) {
                        match = tag.hash;
                    } else {
                        Tag comp = grammar.single_tags.get(tag.variable_hash);
                        if ((comp.type & T_REGEXP) != 0) {
                            if ((doesTagMatchRegexp(foundEntry.getValue(), comp,bypass_index)) != 0){
                                match = tag.hash;
                            }
                        } else if ((comp.type & T_CASE_INSENSITIVE) != 0) {
                            if ((doesTagMatchIcase(foundEntry.getValue(), comp, bypass_index)) != 0){
                                match = tag.hash;
                            }
                        } else if (comp.hash == foundEntry.getValue()) {
                            match = tag.hash;
                        }
                    }
                }
            }
        } else if ((tag.type & T_PAR_LEFT) != 0) {
            if (par_left_tag != 0 && reading.parent.local_number == par_left_pos && reading.tags.contains(par_left_tag)){
                match = grammar.tag_any;
            }
        } else if ((tag.type & T_PAR_RIGHT) != 0) {
            if (par_right_tag != 0 && reading.parent.local_number == par_right_pos && reading.tags.contains(par_right_tag)){
                match = grammar.tag_any;
            }
        } else if ((tag.type & T_ENCL) != 0) {
            SingleWindow sw = reading.parent.parent;
            int c = -1;
            Cohort p = null;
            // C++ auto c = std::find (sw.all_cohorts.begin() + reading.parent.local_number, -1, reading.parent);
            for(int i=reading.parent.local_number; i<sw.all_cohorts.size(); i++){
                if(sw.all_cohorts.get(i) == reading.parent){
                    c = i;
                    p = reading.parent;
                }
            }
            ++c;
            if (p != null && p.enclosed != 0){
                match = 1;
            }
        } else if ((tag.type & T_TARGET) != 0) {
            if (rule_target != null && reading.parent == rule_target) {
                match = grammar.tag_any;
            }
        } else if ((tag.type & T_MARK) != 0) {
            if (reading.parent == get_mark()) {
                match = grammar.tag_any;
            }
        } else if ((tag.type & T_ATTACHTO) != 0) {
            if (reading.parent == get_attach_to().cohort) {
                match = grammar.tag_any;
            }
        } else if ((tag.type & T_SAME_BASIC) != 0) {
            if (reading.hash_plain == same_basic) {
                match = grammar.tag_any;
            }
        } else if ((tag.type & T_CONTEXT) != 0) {
            if (context_stack.size() > 1) {
                List<Cohort> list = context_stack.get(context_stack.size() - 2).context;
                if (tag.context_ref_pos <= list.size()) {
                    if (reading.parent == list.get(tag.context_ref_pos - 1)) {
                        match = grammar.tag_any;
                    }
                }
            }
        }

        if (match != 0) {
            ++match_single;
            retval = match;
        }

        return retval;
    }

    private boolean doesSetMatchReading_trie(Reading reading, SetGrammar theset, SortedMap<Tag, TagTrie.TrieNodeT> trie, boolean unif_mode) {
        for (Map.Entry<Tag, TagTrie.TrieNodeT> kv : trie.entrySet()) {
            boolean match = (doesTagMatchReading(reading, kv.getKey(), unif_mode) != 0);
            if (match) {
                if ((kv.getKey().type & T_FAILFAST) != 0) {
                    continue;
                }
                if (kv.getValue().terminal) {
                    if (unif_mode && check_not_unif_tags(theset.number, kv)) {
                        continue;
                    }
                    return true;
                }
                if (kv.getValue().trie != null && doesSetMatchReading_trie(reading, theset, kv.getValue().trie, unif_mode)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Tests whether a given reading matches a given LIST set.
     * In the <a href="https://edu.visl.dk/cg3_performance.html">test data</a>, this function is executed 1073969 times.
     *
     * @param reading The reading to test
     * @param theset The hash of the set to test against
     * @param unif_mode Used to signal that a parent set was a $$unified set
     */
    boolean doesSetMatchReading_tags(Reading reading, SetGrammar theset, boolean unif_mode) {
        boolean retval = false;

        if (!theset.ff_tags.empty()) {
            for (Tag tag : theset.ff_tags.get()) {
                if ((doesTagMatchReading(reading, tag, unif_mode)) != 0) {
                    return false;
                }
            }
        }

        // If there are no special circumstances the first test boils down to finding whether the tag stores intersect
        // 80% of calls try this first.
        if (!theset.trie.isEmpty() && !reading.tags_plain.empty()) {
            // 1. iiter = theset.trie.lower_bound(...)
            Tag firstTag = grammar.single_tags.get(reading.tags_plain.front());
            Iterator<Map.Entry<Tag, TagTrie.TrieNodeT>> iiter = theset.trie.tailMap(firstTag).entrySet().iterator();
            Map.Entry<Tag, TagTrie.TrieNodeT> currEntry = iiter.hasNext() ? iiter.next() : null;

            // 2. oiter = reading.tags_plain.lower_bound(...)
            Long firstTrieHash = theset.trie.firstKey().hash;
            int oiter = reading.tags_plain.lowerBound(firstTrieHash);
            Long currOHash = reading.tags_plain.at(oiter);

            while (currOHash != null && currEntry != null) {
                if (currOHash == currEntry.getKey().hash) {
                    if (currEntry.getValue().terminal) {
                        if (unif_mode && check_not_unif_tags(theset.number, currEntry)) {
                            // C++ ++iiter;
                            currEntry = iiter.hasNext() ? iiter.next() : null;
                            continue;
                        }
                        retval = true;
                        break;
                    }
                    if (currEntry.getValue().trie != null
                            && doesSetMatchReading_trie(reading, theset, currEntry.getValue().trie, unif_mode)) {
                        retval = true;
                        break;
                    }
                    // C++ ++iiter;
                    currEntry = iiter.hasNext() ? iiter.next() : null;
                }
                while (oiter < reading.tags_plain.size() && currEntry != null
                        && currOHash < currEntry.getKey().hash) {
                    oiter++;
                }
                while (currEntry != null && currOHash < currEntry.getKey().hash) {
                     currEntry = iiter.hasNext() ? iiter.next() : null;
                }
            }
        }

        if (!retval && !theset.trie_special.isEmpty()) {
            retval = doesSetMatchReading_trie(reading, theset, theset.trie_special, unif_mode);
        }
        return retval;
    }

    boolean doesSetMatchReading(Reading reading, long set, boolean bypass_index) {
        return doesSetMatchReading(reading, set, bypass_index, false);
    }

    /**
     * Tests whether a given reading matches a given "LIST" or "SET" set.
     * In the <a href="https://edu.visl.dk/cg3_performance.html">test data</a>, this function is executed 5746792 times,
     * of which only 1700292 make it past the first index check.
     *
     * @param reading The reading to test
     * @param set The hash of the set to test against
     * @param bypass_index Flag whether to bypass indexes; needed for certain tests, such as unification and sets with special tags
     * @param unif_mode Used to signal that a parent set was a $$unified set
     */
    boolean doesSetMatchReading(Reading reading, long set, boolean bypass_index, boolean unif_mode) {
        // Check whether we have previously seen that this set matches or doesn't match this reading.
        // These indexes are cleared every ((num_windows+4)*2+1) windows to avoid memory ballooning.
        // Only 30% of tests get past this.
        // ToDo: This is not good enough...while numeric tags are special, their failures can be indexed.
        if (!bypass_index && !unif_mode) {
            if (index_readingSet_no.get((int) set) == reading.hash) {
                return false;
            }
            if (index_readingSet_yes.get((int) set) == reading.hash) {
                return true;
            }
        }

        boolean retval = false;

        // ToDo: Make all places have Set* directly so we don't need to perform this lookup.
	    SetGrammar theset = grammar.sets_list.get((int) set);

        // The (*) set always matches.
        if ((theset.type & ST_ANY) != 0) {
            retval = true;
        }
        // If there are no sub-sets, it must be a LIST set.
        else if (theset.sets.isEmpty()) {
            retval = doesSetMatchReading_tags(reading, theset, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode);
        }
        // &&unified sets
        else if ((theset.type & ST_SET_UNIFY) != 0) {
            // First time, figure out all the sub-sets that match the reading and store them for later comparison
            SortedVector<Long> usets = context_stack.getLast().unif_sets.get(theset.number);
            if (usets.empty()) {
			SetGrammar uset = grammar.sets_list.get(theset.sets.getFirst().intValue());
			int size = uset.sets.size();
                for (int i = 0; i < size; ++i) {
				SetGrammar tset = grammar.sets_list.get(uset.sets.get(i).intValue());
                    if (doesSetMatchReading(reading, tset.number, bypass_index, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode)) {
                        usets.insert(tset.number);
                    }
                }
                retval = !usets.empty();
            }
            // Subsequent times, test whether any of the previously stored sets match the reading
            else {
                SortedVector<Long> sets = ss_u32sv.get().value();
                for (long usi : usets.get()) {
                    if (doesSetMatchReading(reading, usi, bypass_index, unif_mode)) {
                        sets.insert(usi);
                    }
                }
                retval = !sets.empty();
            }
        }
        else {
            // If all else fails, it must be a "SET" set.
            // Loop through the sub-sets and apply the set operators
            int size = theset.sets.size();
            for (int i = 0; i < size; ++i) {
                boolean match = doesSetMatchReading(reading, theset.sets.get(i), bypass_index, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode);
                boolean failfast = false;
                // Operator OR does not modify match, so simply skip it.
                // The result of doing so means that the other operators gain precedence.
                while (i < size - 1 && theset.set_ops.get(i) != S_OR) {
                    switch (theset.set_ops.get(i)) {
                        case S_PLUS:
                            if (match) {
                                match = doesSetMatchReading(reading, theset.sets.get(i + 1), bypass_index, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode);
                            }
                            break;
                        // Failfast makes a difference in A OR B ^ C OR D, where - does not.
                        case S_FAILFAST:
                            if (doesSetMatchReading(reading, theset.sets.get(i + 1), bypass_index, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode)) {
                                match = false;
                                failfast = true;
                            }
                            break;
                        case S_MINUS:
                            if (match) {
                                if (doesSetMatchReading(reading, theset.sets.get(i + 1), bypass_index, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode)) {
                                    match = false;
                                }
                            }
                            break;
                        default:
                            throw new RuntimeException("Set operator not implemented!");
                    }
                    ++i;
                }
                if (match) {
                    ++match_sub;
                    retval = true;
                    break;
                }
                if (failfast) {
                    ++match_sub;
                    break;
                }
            }
            // Propagate unified tag to other sets of this set, if applicable
            if ((unif_mode || (theset.type & ST_TAG_UNIFY) != 0) && !context_stack.isEmpty()) {
                Map<Long, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = context_stack.getLast().unif_tags;
			    Map.Entry<Tag, TagTrie.TrieNodeT> tag = null;
                for (int i = 0; i < size; ++i) {
                    Map.Entry<Tag, TagTrie.TrieNodeT> it = unif_tags.get(theset.sets.get(i));
                    if (it != null) {
                        tag = it;
                        break;
                    }
                }
                if (tag != null) {
                    for (int i = 0; i < size; ++i) {
                        unif_tags.put(theset.sets.get(i),tag);
                    }
                }
            }
        }

        // Store the result in the indexes in hopes that later runs can pull it directly from them.
        if (retval) {
            index_readingSet_yes.add((int) set, reading.hash);
        }
        else {
            if ((theset.type & ST_TAG_UNIFY) == 0 && !unif_mode) {
                index_readingSet_no.add((int) set,reading.hash);
            }
        }

        return retval;
    }

    boolean doesSetMatchCohort_helper(Cohort cohort, Reading reading, SetGrammar theset, dSMC_Context context) {
        boolean retval = false;
        Map<Long, Map.Entry<Tag, TagTrie.TrieNodeT>> utags = ss_utags.get().value();
        Map<Long, SortedVector<Long>> usets = ss_usets.get().value();
        int orz = (context_stack.isEmpty() ? 0 : context_stack.getLast().regexgrp_ct);

        if (context != null && ((current_rule.flags & Strings.FL_CAPTURE_UNIF) == 0) && (theset.type & ST_CHILD_UNIFY) != 0 && !context_stack.isEmpty()) {
		    utags = context_stack.getLast().unif_tags;
		    usets = context_stack.getLast().unif_sets;
        }
        if (doesSetMatchReading(reading, theset.number, (theset.type & (ST_CHILD_UNIFY | ST_SPECIAL)) != 0)) {
            retval = true;
            if (context != null) {
                if ((context.options & POS_ATTACH_TO) != 0) {
                    reading.matched_target = true;
                }
                context.matched_target = true;
            }
        }
        if (retval && context != null && (context.options & POS_NOT) != 0) {
            retval = false;
        }
        if (retval && context != null && !context.in_barrier) {
            retval = doesSetMatchCohort_testLinked(cohort, theset, context);
            if ((context.options & POS_ATTACH_TO) != 0) {
                reading.matched_tests = retval;
                if (retval && !context_stack.isEmpty()) {
                    context_stack.getLast().attach_to.cohort = cohort;
                    // This will be set by doesSetMatchCohortNormal
                    context_stack.getLast().attach_to.reading = null;
                    context_stack.getLast().attach_to.subreading = reading;
                }
            }
        }
        if (!retval && context != null && (current_rule.flags & FL_CAPTURE_UNIF) == 0 && (theset.type & ST_CHILD_UNIFY) != 0
                && !context_stack.isEmpty() && (utags.size() != context_stack.getLast().unif_tags.size()
                || utags != context_stack.getLast().unif_tags)) {
            context_stack.getLast().unif_tags = utags;
        }
        if (!retval && context != null && (current_rule.flags & FL_CAPTURE_UNIF) == 0 && ((theset.type & ST_CHILD_UNIFY) != 0)
                && !context_stack.isEmpty() && usets.size() != context_stack.getLast().unif_sets.size()) {
            context_stack.getLast().unif_sets = usets;
        }
        if (!retval && !context_stack.isEmpty()) {
            context_stack.getLast().regexgrp_ct = orz;
        }
        return retval;
    }

    private boolean doesSetMatchCohort_testLinked(Cohort cohort, SetGrammar theset, dSMC_Context context) {
        boolean retval = true;
        boolean reset = false;
	    ContextualTest linked = null;
        Cohort min = null;
        Cohort max = null;

        if (context.test != null && context.test.linked != null) {
            linked = context.test.linked;
        }
        else if (!tmpl_cntx.linked.isEmpty()) {
            min = tmpl_cntx.min;
            max = tmpl_cntx.max;
            linked = tmpl_cntx.linked.getLast();
            tmpl_cntx.linked.removeLast();
            reset = true;
        }
        if (linked != null) {
            if (!context.did_test) {
                if ((linked.pos & ContextualTest.POS_NO_PASS_ORIGIN) != 0) {
                    context.matched_tests = (runContextualTest(cohort.parent, cohort.local_number, linked, context.deep, cohort) != null);
                }
                else {
                    context.matched_tests = (runContextualTest(cohort.parent, cohort.local_number, linked, context.deep, context.origin) != null);
                }
                if ((theset.type & ST_CHILD_UNIFY) == 0) {
                    context.did_test = true;
                }
            }
            retval = context.matched_tests;
        }
        if (reset) {
            tmpl_cntx.linked.addLast(linked);
        }
        if (!retval) {
            tmpl_cntx.min = min;
            tmpl_cntx.max = max;
        }
        return retval;
    }

    boolean doesSetMatchCohortNormal(Cohort cCohort, long number) {
        return doesSetMatchCohortNormal(cCohort, number, null);
    }

    boolean doesSetMatchCohortNormal(Cohort cohort, long set, dSMC_Context context){
        boolean retval = false;
        if (!(context == null || ((context.options & (POS_LOOK_DELETED | POS_LOOK_DELAYED | POS_LOOK_IGNORED | POS_NOT))!= 0)
                && (set >= cohort.possible_sets.size() || !(cohort.possible_sets.get((int) set))))) {
            return false;
        }

	    SetGrammar theset = grammar.sets_list.get((int) set);
        if (cohort.wread != null && (context == null|| !context.in_barrier)) {
            retval = doesSetMatchCohort_helper(cohort, cohort.wread, theset, context);
        }

        if (retval && (context == null || context.did_test)) {
            return true;
        }

        List<List<Reading>> lists = new ArrayList<>();
        lists.add(cohort.readings); // TODO revisar
        if (context != null && ((context.options & POS_LOOK_DELETED)!=0)) {
            lists.addFirst(cohort.deleted);
        }
        if (context != null && (context.options & POS_LOOK_DELAYED) != 0) {
            lists.add(2, cohort.delayed);
        }
        if (context != null && ((context.options & POS_LOOK_IGNORED)!=0)) {
            lists.add(3, cohort.ignored);
        }

        for (List<Reading> list : lists) {
            if (list == null) {
                continue;
            }
            for (Reading reading : list) {
                Reading reading_head = reading;
                if (context != null && context.test != null) {
                    // ToDo: Barriers need some way to escape sub-readings
                    reading = get_sub_reading(reading, context.test.offset_sub);
                    if (reading == null) {
                        continue;
                    }
                }
                if (!reading.active && context != null && ((context.options & POS_ACTIVE)!=0)) {
                    continue;
                }
                if (reading.active && context != null && ((context.options & POS_INACTIVE)!= 0)) {
                    continue;
                }
                if (doesSetMatchCohort_helper(cohort, reading, theset, context)) {
                    retval = true;
                    // if there's a subreading, _helper doesn't know the
                    // parent, so set it here
                    if (!context_stack.isEmpty() &&
                            context_stack.getLast().attach_to.cohort == cohort &&
                            context_stack.getLast().attach_to.subreading == reading) {
                        context_stack.getLast().attach_to.reading = reading_head;
                    }
                }
                if (retval && (context == null || !(context.test != null && context.test.linked != null) || context.did_test)) {
                    return retval;
                }
            }
        }

        if (context != null && context.matched_target && ((context.options & POS_NOT) != 0)) {
            retval = doesSetMatchCohort_testLinked(cohort, theset, context);
        }

        if (context != null && context.matched_target && (context.options & (POS_ACTIVE | POS_INACTIVE)) == 0) {
            if (!grammar.sets_any.isEmpty() || set >= grammar.sets_any.size() || !grammar.sets_any.get((int) set)) {
                boolean was_sub = (context.test != null && (context.test.offset_sub != 0));
                if (!was_sub && set < cohort.possible_sets.size()) {
                    // C++ cohort->possible_sets->reset(set);
                    cohort.possible_sets.clear((int) set);
                }
            }
        }

        return retval;
    }

    private boolean doesSetMatchCohortCareful(Cohort cohort, long set, dSMC_Context context) {
        boolean retval = false;

        if (!(context==null || (context.options & (POS_LOOK_DELETED | POS_LOOK_DELAYED | POS_LOOK_IGNORED | POS_NOT)) != 0)
                && (set >= cohort.possible_sets.size() || !cohort.possible_sets.get((int) set))) {
            return retval;
        }

	    SetGrammar theset = grammar.sets_list.get((int) set);

        List<List<Reading>> lists = new ArrayList<>(4);
        lists.addFirst(cohort.readings);
        if (context != null && ((context.options & POS_LOOK_DELETED) != 0)) {
            lists.set(1, cohort.deleted);
        }
        if (context != null && ((context.options & POS_LOOK_DELAYED) != 0)) {
            lists.set(2, cohort.delayed);
        }
        if (context != null && ((context.options & POS_LOOK_IGNORED) != 0)) {
            lists.set(3, cohort.ignored);
        }

        for (List<Reading> list : lists) {
            if (list == null) {
                continue;
            }
            for (Reading reading : list) {
                if (context != null && context.test != null) {
                    // ToDo: Barriers need some way to escape sub-readings
                    reading = get_sub_reading(reading, context.test.offset_sub);
                    if (reading == null) {
                        continue;
                    }
                }
                if (!reading.active && context != null && (context.options & POS_ACTIVE) != 0) {
                    continue;
                }
                if (reading.active && context != null && (context.options & POS_INACTIVE) != 0) {
                    continue;
                }
                retval = doesSetMatchCohort_helper(cohort, reading, theset, context);
                if (!retval) {
                    break;
                }
            }
            if (!retval) {
                break;
            }
        }

        if (context != null && !context.matched_target && (context.options & POS_NOT) != 0) {
            retval = doesSetMatchCohort_testLinked(cohort, theset, context);
        }

        return retval;
    }

    /* GrammarApplication_reflow.cpp */

    private Tag makeBaseFromWord(Tag tag) {
        int len = tag.tag.length();
        if (len < 4) {
            return tag;
        }
        ThreadLocal<StringBuilder> n = new ThreadLocal<>();
        StringBuilder sb = n.get();
        sb.setLength(len-2);
        sb.setCharAt(0, '"');
        sb.setCharAt(len-3, '"');
        sb.replace(1, len-4, String.valueOf(tag.tag)); // TODO revisar
        return addTag(String.valueOf(sb));
    }

    public long addTagToReading(Reading reading, Integer utag, boolean rehash){
            Tag tag;
            tag = grammar.single_tags.get(utag);
            return addTagToReading(reading, tag, rehash);
    }

    private Tag generateVarstringTag(Tag tag) {
        StringBuilder tmp = new StringBuilder();
        tmp.append(tag.tag);
        boolean did_something = false;
        // Convert %[UuLl] and $1-9 markers to control codes to avoid having combined %$1 accidentally match %L or have $s in data be filled
        String[] raw = { STR_VSu_raw, STR_VSU_raw, STR_VSl_raw, STR_VSL_raw, STR_VS1_raw, STR_VS2_raw, STR_VS3_raw, STR_VS4_raw, STR_VS5_raw, STR_VS6_raw, STR_VS7_raw, STR_VS8_raw, STR_VS9_raw };
        String[] x01 = { STR_VSu, STR_VSU, STR_VSl, STR_VSL, STR_VS1, STR_VS2, STR_VS3, STR_VS4, STR_VS5, STR_VS6, STR_VS7, STR_VS8, STR_VS9 };

        for(int i=0; i<13; ++i){
            findAndReplace(tmp, raw[i], x01[i]);
        }

        // Replace unified sets with their matching tags
        if (tag.vs_sets != null) {
            for (int i = 0; i < tag.vs_sets.size(); ++i) {
                List<Tag> tags = ss_taglist.get().value();
                getTagList(tag.vs_sets.get(i), tags);
                StringBuilder rpl = new StringBuilder();
                // If there are multiple tags, such as from CompositeTags, put _ between them
                int j;
                for(j=0; j<tags.size(); j++){
                    rpl.append(tags.get(j).tag);
                    if(tags.size()-j > 1) {
                        rpl.append('_');
                    }
                }
                if (findAndReplace(tmp, tag.vs_names.get(i), rpl.toString()) == 1) {
                    did_something = true;
                }
            }
        }

        // Replace $1-$9 with their respective match groups
        String[] grp = { STR_VS1, STR_VS2, STR_VS3, STR_VS4, STR_VS5, STR_VS6, STR_VS7, STR_VS8, STR_VS9 };
        for (int i = 0; i < context_stack.getLast().regexgrp_ct && i < 9; ++i) {
            if (findAndReplace(tmp, grp[i], context_stack.getLast().regexgrps.get(i)) != 0) {
                did_something = true;
            }
        }

        // Handle %U %u %L %l markers.
        boolean found;
        do {
            found = false;
            int pos, mpos = -1;
            if ((pos = tmp.lastIndexOf(STR_VSu, 0)) != -1) {
                found = true;
                mpos = Integer.max(mpos, pos);
            }
            if ((pos = tmp.lastIndexOf(STR_VSU, mpos)) != -1) {
                found = true;
                mpos = Integer.max(mpos, pos);
            }
            if ((pos = tmp.lastIndexOf(STR_VSl, mpos)) != -1) {
                found = true;
                mpos = Integer.max(mpos, pos);
            }
            if ((pos = tmp.lastIndexOf(STR_VSL, mpos)) != -1) {
                found = true;
                mpos = Integer.max(mpos, pos);
            }
            if (found && mpos != -1) {
                char mode = tmp.charAt(mpos + 1);
                tmp.delete(mpos, 2);
                if (mode == 'u') {
                    String range = tmp.substring(mpos, 1);
                    range = range.toUpperCase();
                    tmp.setCharAt(mpos, range.charAt(0));
                }
                else if (mode == 'U') {
                    String range = tmp.substring(mpos);
                    range = range.toUpperCase();
                    tmp = new StringBuilder(tmp.substring(0, mpos));
                    tmp.append(range);
                }
                else if (mode == 'l') {
                    String range = tmp.substring(mpos, 1);
                    range = range.toLowerCase();
                    tmp.setCharAt(mpos, range.charAt(0));
                }
                else if (mode == 'L') {
                    String range = tmp.substring(mpos);
                    range = range.toLowerCase();
                    tmp = new StringBuilder(tmp.substring(0, mpos));
                    tmp.append(range);
                }
                did_something = true;
            }
        } while (found);

        if ((tag.type & T_CASE_INSENSITIVE) != 0) {
            tmp.append('i');
        }
        if ((tag.type & T_REGEXP) != 0){
            tmp.append('r');
        }

        String nt = tmp.toString();
        if (!did_something && Objects.equals(nt, tag.tag.toString())) {
            System.err.printf("Warning: Unable to generate from tag '%S'! Possibly missing KEEPORDER and/or capturing regex from grammar on line %d before input line %d.\n",
                    tag.tag, grammar.lines, numLines);
            System.err.flush();
        }
        return addTag(nt, tag.type);
    }

    public long addTagToReading(Reading reading, long hash){
        return addTagToReading(reading, hash, false);
    }

    public long addTagToReading(Reading reading, Tag tag){
        return addTagToReading(reading, tag, false);
    }

    public long addTagToReading(Reading reading, Tag tag, boolean rehash) {
        if (tag.type == T_VARSTRING) {
            tag = generateVarstringTag(tag);
        }

        boolean it = grammar.sets_by_tag.containsKey(tag.hash);
        if (it) {
            BitSet it_second = grammar.sets_by_tag.get(tag.hash);
            // C++ reading.parent.possible_sets.resize(std::max(reading.parent.possible_sets.size(), it.second.size()));
            // C++ reading.parent->possible_sets |= it->second;
            reading.parent.possible_sets.or(it_second);
        }
        reading.tags.insert(tag.hash);
        reading.tags_list.addLast(tag.hash);
        reading.tags_bloom.insert(tag.hash);
        // ToDo: Remove for real ordered mode
        if (ordered) {
            if (!reading.tags_string.isEmpty()) {
                reading.tags_string += ' ';
            }
            reading.tags_string += tag.tag;
            reading.tags_string_hash = hash_value(reading.tags_string);
        }
        if (grammar.parentheses.containsKey(tag.hash)) {
            reading.parent.is_pleft = tag.hash;
        }
        if (grammar.parentheses_reverse.containsKey(tag.hash)) {
            reading.parent.is_pright = tag.hash;
        }

        if (tag.type == T_MAPPING || tag.tag.charAt(0) == grammar.mapping_prefix) {
            tag.type |= T_MAPPING;
            if (reading.mapping != null && reading.mapping != tag) {
                System.err.print("Error: addTagToReading() cannot add a mapping tag to a reading which already is mapped!\n");
                System.exit(1);
            }
            reading.mapping = tag;
        }
        if (tag.type == (T_TEXTUAL | T_WORDFORM | T_BASEFORM)) {
            reading.tags_textual.insert(tag.hash);
            reading.tags_textual_bloom.insert(tag.hash);
        }
        if (tag.type == T_NUMERICAL) {
            reading.tags_numerical.put(tag.hash, tag);
            reading.parent.type &= ~CT_NUM_CURRENT;
        }
        if (reading.baseform == 0 && (tag.type == T_BASEFORM)) {
            reading.baseform = tag.hash;
        }
        if (parse_dep && (tag.type & T_DEPENDENCY) != 0 && (reading.parent.type & CT_DEP_DONE) == 0) {
            reading.parent.dep_self = tag.dep_self;
            reading.parent.dep_parent = tag.dep_parent;
            if (tag.dep_parent == tag.dep_self) {
                reading.parent.dep_parent = DEP_NO_PARENT;
            }
            has_dep = true;
        }
        if (grammar.has_relations && ((tag.type & T_RELATION) != 0)) {
            if ((tag.dep_parent == 0 && tag.comparison_hash == 0)) {
                reading.parent.relations_input.get(tag.comparison_hash).insert(tag.dep_parent);
            }
            if (tag.dep_self != 0) {
                gWindow.relation_map.put(tag.dep_self, reading.parent.global_number);
            }
            has_relations = true;
            reading.parent.setRelated();
        }
        if ((tag.type & T_SPECIAL) == 0) {
            reading.tags_plain.insert(tag.hash);
            reading.tags_plain_bloom.insert(tag.hash);
        }
        if (rehash) {
            reading.rehash();
        }

        if (grammar.has_bag_of_tags) {
            Reading bot = reading.parent.parent.bag_of_tags;
            bot.tags.insert(tag.hash);
            bot.tags_list.addLast(tag.hash);
            bot.tags_bloom.insert(tag.hash);

            if (tag.type == (T_TEXTUAL | T_WORDFORM | T_BASEFORM)) {
                bot.tags_textual.insert(tag.hash);
                bot.tags_textual_bloom.insert(tag.hash);
            }
            if (tag.type == T_NUMERICAL) {
                bot.tags_numerical.put(tag.hash, tag);
            }
            if (reading.baseform != 1 && (tag.type == T_BASEFORM)) {
                bot.baseform = tag.hash;
            }
            if (!(tag.type == T_SPECIAL)) {
                bot.tags_plain.insert(tag.hash);
                bot.tags_plain_bloom.insert(tag.hash);
            }
            if (rehash) {
                bot.rehash();
            }
        }

        return tag.hash;
    }

    private void reflowTextuals() {
        for (SingleWindow swit : gWindow.previous) {
            reflowTextuals_SingleWindow(swit);
        }
        reflowTextuals_SingleWindow(gWindow.current);
        for (SingleWindow swit : gWindow.next) {
            reflowTextuals_SingleWindow(swit);
        }
    }

    void reflowTextuals_SingleWindow(SingleWindow sw) {
        for (Cohort it : sw.all_cohorts) {
            reflowTextuals_Cohort(it);
        }
    }

    void reflowTextuals_Reading(Reading r) {
        if (r.next != null) {
            reflowTextuals_Reading(r.next);
        }
        for (Long it : r.tags.get()) {
            Tag tag = grammar.single_tags.get(it);
            if ((tag.type & T_TEXTUAL) != 0) {
                r.tags_textual.insert(it);
                r.tags_textual_bloom.insert(it);
            }
        }
    }

    void reflowTextuals_Cohort(Cohort c) {
        for (Reading it : c.readings) {
            reflowTextuals_Reading(it);
        }
        for (Reading it : c.deleted) {
            reflowTextuals_Reading(it);
        }
        for (Reading it : c.ignored) {
            reflowTextuals_Reading(it);
        }
        for (Reading it : c.delayed) {
            reflowTextuals_Reading(it);
        }
    }

    private void reflowDependencyWindow() {
        reflowDependencyWindow(0);
    }

    private void reflowDependencyWindow(long max) {
        if (dep_delimit != 0 && max == 0 && !input_eof && !gWindow.next.isEmpty()
                && gWindow.next.getLast().cohorts.size() > 1) {
            max = gWindow.next.getLast().cohorts.get(1).global_number;
        }

        if (gWindow.dep_window.isEmpty()|| gWindow.dep_window.entrySet().iterator().next().getValue().parent.number == 0) {
            gWindow.dep_window.put((long) 0, gWindow.current.cohorts.getFirst());
        }
	else if (!gWindow.dep_window.containsKey((long) 0)) {
            // This has to be done in 2 steps or it will segfault on Linux for some reason...
            // Turns out g++ evaluates left side of = first, and MSVC++ does right side first, so g++ accessed its own newly created [0] at .begin()
            Cohort tmp = gWindow.dep_window.entrySet().iterator().next().getValue().parent.cohorts.getFirst();
            gWindow.dep_window.put((long) 0, tmp);
        }
        if (gWindow.cohort_map.isEmpty()) {
            gWindow.cohort_map.put((long) 0, gWindow.current.cohorts.getFirst());
        }
        else if (!gWindow.cohort_map.containsKey((long) 0)) {
            Cohort tmp = gWindow.current.cohorts.getFirst();
            Cohort c = gWindow.cohort_map.entrySet().iterator().next().getValue();
            if (c.parent != null) {
                tmp = c.parent.cohorts.getFirst();
            }
            gWindow.cohort_map.put((long) 0, tmp);
        }

        for (Iterator<Map.Entry<Long, Cohort>> begin = gWindow.dep_window.entrySet().iterator(); !begin.hasNext();) {
            while (begin.next() != null && ((begin.next().getValue().type & CT_DEP_DONE) != 0 || begin.next().getValue().dep_self == 0)) {
                begin.next();
            }
            gWindow.dep_map = null;

            Map.Entry<Long, Cohort> end = begin.next();
            for (; end != -1; ++end) {
                Cohort cohort = end.getValue();
                if ((cohort.type & CT_DEP_DONE)!=0) {
                    continue;
                }
                if (cohort.dep_self == 0) {
                    continue;
                }
                if (max != 0 && cohort.global_number >= max) {
                    break;
                }
                if (gWindow.dep_map.containsKey(cohort.dep_self)) {
                    break;
                }
                gWindow.dep_map.put(cohort.dep_self, cohort.global_number);
                cohort.dep_self = cohort.global_number;
            }

            if (gWindow.dep_map.isEmpty()) {
                break;
            }

            gWindow.dep_map.put((long) 0, 0L);
            for (; begin != end; ++begin) {
                Cohort cohort = begin.next().getValue();
                if (max != 0 && cohort.global_number >= max) {
                    break;
                }
                if (cohort.dep_parent == DEP_NO_PARENT) {
                    continue;
                }
                if (cohort.dep_self == cohort.global_number) {
                    if ((cohort.type & CT_DEP_DONE) == 0 && !gWindow.dep_map.containsKey(cohort.dep_parent)) {
                        if (verbosity_level > 0) {
                            System.err.printf(
                                    "Warning: Parent %d of dep %d in cohort %d of window %d does not exist - ignoring.\n",
                                    cohort.dep_parent, cohort.dep_self, cohort.local_number, cohort.parent.number);
                            System.err.flush();
                        }
                        cohort.dep_parent = DEP_NO_PARENT;
                    }
                    else {
                        if ((cohort.type & CT_DEP_DONE) == 0) {
                            cohort.dep_parent = gWindow.dep_map.get(cohort.dep_parent);
                        }
                        gWindow.cohort_map.put((long) 0, cohort.parent.cohorts.getFirst());
                        Cohort tmp = gWindow.cohort_map.get(cohort.dep_parent);
                        if (tmp != null) {
                            tmp.addChild(cohort.dep_self);
                        }
                        cohort.type |= CT_DEP_DONE;
                    }
                }
            }
        }

        gWindow.dep_map.clear();
        gWindow.dep_window.clear();
    }

    void splitMappings(List<Tag> mappings, Cohort cohort, Reading reading){
        splitMappings(mappings, cohort, reading, false);
    }

    void splitMappings(List<Tag> mappings, Cohort cohort, Reading reading, boolean mapped){
        for (int it = 0; it < mappings.size(); it++) {
            Tag tag = mappings.get(it);
            while ((tag.type & T_VARSTRING) != 0) {
                tag = generateVarstringTag(tag);
            }
            if ((tag.type & T_MAPPING) == 0 || tag.tag.charAt(0) == grammar.mapping_prefix) {
                addTagToReading(reading, tag);
                mappings.remove(tag);
            }
            else {
                ++it;
            }
        }

        if (reading.mapping != null) {
            mappings.addLast(reading.mapping);
            delTagFromReading(reading, reading.mapping.hash);
        }

        Tag tag = mappings.getLast();
        mappings.removeLast();
        int i = mappings.size();
        for (Tag ttag : mappings) {
            // To avoid duplicating needlessly many times, check for a similar reading in the cohort that's already got this mapping
            boolean found = false;
            for (Reading itr : cohort.readings) {
                if (itr.hash_plain == reading.hash_plain && itr.mapping != null && itr.mapping.hash == ttag.hash) {
                    found = true;
                    break;
                }
            }
            if (found) {
                continue;
            }
            Reading nr = alloc_reading(reading);
            nr.mapped = mapped;
            nr.number = reading.number - i--;
            long mp = addTagToReading(nr, ttag);
            if (mp != ttag.hash) {
                nr.mapping = grammar.single_tags.get(mp);
            }
            else {
                nr.mapping = ttag;
            }
            cohort.appendReading(nr);
            ++numReadings;
        }

        reading.mapped = mapped;
        long mp = addTagToReading(reading, tag);
        if (mp != tag.hash) {
            reading.mapping = grammar.single_tags.get(mp);
        }
        else {
            reading.mapping = tag;
        }
    }

    private void delTagFromReading(Reading reading, Long utag) {
        reading.tags_list.remove(utag);
        reading.tags.erase(utag);
        reading.tags_textual.erase(utag);
        reading.tags_numerical.remove(utag);
        reading.tags_plain.erase(utag);
        if (reading.mapping != null && utag == reading.mapping.hash) {
            reading.mapping = null;
        }
        if (utag == reading.baseform) {
            reading.baseform = 0;
        }
        reading.rehash();
        reading.parent.type &= ~CT_NUM_CURRENT;
    }

    private void delTagFromReading(Reading reading, Tag tag) {
        delTagFromReading(reading, tag.hash);
    }

    /* GrammarApplication_runContextualTest.cpp */

    Cohort runSingleTest(Cohort cohort, ContextualTest test, int rvs, boolean retval, Cohort deep, Cohort origin) {
        int regexgrpz = context_stack.getLast().regexgrp_ct;
        if ((test.pos & POS_MARK_SET) != 0) {
            set_mark(cohort);
        }
        if ((test.pos & POS_ATTACH_TO) != 0) {
            if (get_attach_to().cohort != cohort) {
                // Clear readings for rules that care about readings
                List<List<Reading>> lists = new ArrayList<>(4);
                lists.addFirst(cohort.readings);
                if ((test.pos & POS_LOOK_DELETED) != 0) {
                    lists.set(1, cohort.deleted);
                }
                if ((test.pos & POS_LOOK_DELAYED) != 0) {
                    lists.set(2, cohort.delayed);
                }
                if ((test.pos & POS_LOOK_IGNORED) != 0) {
                    lists.set(3, cohort.ignored);
                }

                for (List<Reading> list : lists) {
                    if (list == null) {
                        continue;
                    }
                    for (Reading reading : list) {
                        reading.matched_target = false;
                        reading.matched_tests = false;
                    }
                }
            }
        }
        if ((test.pos & POS_WITH) != 0) {
            merge_with = cohort;
        }
        if (deep != null) {
		    deep = cohort;
        }

        // dSMC_Context context = { test, deep, origin, test.pos };
        dSMC_Context context = new dSMC_Context(test, deep, origin, test.pos);

        if ((test.pos & POS_CAREFUL) != 0) {
		    retval = doesSetMatchCohortCareful(cohort, test.target, context);
            if (!context.matched_target && ((test.pos & POS_SCANFIRST) != 0)) {
                context.did_test = true;
                // Intentionally ignoring return value to set up context.matched_target
                doesSetMatchCohortNormal(cohort, test.target, context);
            }
        }
        else {
		    retval = doesSetMatchCohortNormal(cohort, test.target, context);
        }

        if (origin != null && (test.offset != 0 || (test.pos & (POS_SCANALL | POS_SCANFIRST)) != 0)
                && origin == cohort && origin.local_number != 0) {
            cohort = null;
            rvs |= TRV_BREAK;
        }
        if (context.matched_target && (test.pos & POS_SCANFIRST) != 0) {
            rvs |= TRV_BREAK;
        }
        else if ((test.pos & (POS_SCANALL | POS_SCANFIRST | POS_DEP_DEEP | POS_DEP_GLOB)) == 0) {
            rvs |= TRV_BREAK | TRV_BREAK_DEFAULT;
        }

        boolean broken = (rvs & TRV_BREAK) != 0;

        context.test = null;
        context.deep = null;
        context.origin = null;
        context.did_test = true;
        if (test.barrier != 0 && cohort != null) {
            context = new dSMC_Context(null, null, null,
                    test.pos & ~POS_CAREFUL, false, false, false, true);
            boolean barrier = doesSetMatchCohortNormal(cohort, test.barrier, context);
            if (barrier) {
                seen_barrier = true;
                rvs |= TRV_BREAK | TRV_BARRIER;
                rvs &= ~TRV_BREAK_DEFAULT;
            }
        }
        if (test.cbarrier != 0 && cohort != null) {
            context = new dSMC_Context(null, null, null, test.pos | POS_CAREFUL, false,
                    false, false, true);
            boolean cbarrier = doesSetMatchCohortCareful(cohort, test.cbarrier, context);
            if (cbarrier) {
                seen_barrier = true;
                rvs |= TRV_BREAK | TRV_BARRIER;
                rvs &= ~TRV_BREAK_DEFAULT;
            }
        }
        if (context.matched_target && retval) {
            rvs |= TRV_BREAK;
        }
        if (!broken && (rvs & TRV_BARRIER) != 0 && (test.pos & MASK_SELF_NB) == MASK_SELF_NB) {
            rvs &= ~(TRV_BREAK | TRV_BARRIER);
        }
        if (!retval) {
            context_stack.getLast().regexgrp_ct = regexgrpz;
        }
        return cohort;
    }

    List<Object> runSingleTest(SingleWindow sWindow, int i, ContextualTest test, int rvs, boolean retval, Cohort deep, Cohort origin) {
        List<Object> elem =  new ArrayList<>();
        if (i >= sWindow.cohorts.size()) {
            rvs |= TRV_BREAK;
		    retval = false;
            elem.add(0, rvs);
            elem.add(1, retval);
            elem.add(2, null);
            return elem;
        }
        Cohort cohort = sWindow.cohorts.get(i);
        elem.add(0, rvs);
        elem.add(1, retval);
        elem.add(2, runSingleTest(cohort, test, rvs, retval, deep, origin));
        return elem;
    }

    Cohort gotACohort(Cohort cohort, boolean retval, ContextualTest test, SingleWindow sWindow){
        if (cohort == null) {
            retval = false;
        }
        if (cohort == null && ((test.pos & POS_NOT) != 0 && test.linked == null)) {
            retval = !retval;
        }
        if ((test.pos & ContextualTest.POS_NEGATE) != 0) {
            retval = !retval;
        }

        if (!retval) {
            cohort = null;
        }
        else if (cohort == null) {
            cohort = sWindow.cohorts.getFirst();
        }

        return cohort;
    }

    Cohort runContextualTest(SingleWindow sWindow, int position, ContextualTest test, Cohort deep, Cohort origin){
        if ((test.pos & ContextualTest.POS_UNKNOWN) != 0) {
            System.err.print("Error: Contextual tests with position '?' cannot be used directly. Provide an override position.\n");
            System.exit(1);
        }

        Cohort cohort = null;
        boolean retval = true;
        SingleWindow orgSWin = sWindow;

        if ((test.pos & ContextualTest.POS_JUMP) != 0) {
            Cohort j = getJ_new(test);
            if (j != null) {
                sWindow = j.parent;
                position = j.local_number;
            }
            else {
                retval = false;
            }
        }
        int pos = position + test.offset;
        if (!retval) {
            // jump failed because position does not exist
            return gotACohort(cohort, retval, test, sWindow);
        }

        if (test.tmpl != null) {
            Cohort cdeep = null;
            cohort = runContextualTest_tmpl(sWindow, position, test, test.tmpl, cdeep, origin);
            if (deep != null) {
			    deep = cdeep;
            }
        }
        else if (!test.ors.isEmpty()) {
            Cohort cdeep = null;
            for (ContextualTest iter : test.ors) {
                dep_deep_seen.clear();
                cohort = runContextualTest_tmpl(sWindow, position, test, iter, cdeep, origin);
                if (cohort != null) {
                    break;
                }
            }
            if (deep != null) {
			    deep = cdeep;
            }
        }
        else {
            cohort = getCohortInWindow(sWindow, position, test, pos);
        }

        if (cohort == null) {
            retval = false;
        }
        else if (test.tmpl != null || !test.ors.isEmpty()) {
            // nothing...
        }
        else {
            if ((test.pos & POS_PASS_ORIGIN) != 0) {
                origin = sWindow.cohorts.getFirst();
            }
            if (deep != null) {
			    deep = cohort;
            }
            if (tmpl_cntx.in_template) {
                long gpos = make_64(cohort.parent.number, cohort.local_number);
                if (tmpl_cntx.min == null || gpos < make_64(tmpl_cntx.min.parent.number, tmpl_cntx.min.local_number)) {
                    tmpl_cntx.min = cohort;
                }
                if (tmpl_cntx.max == null || gpos > make_64(tmpl_cntx.max.parent.number, tmpl_cntx.max.local_number)) {
                    tmpl_cntx.max = cohort;
                }
                if (deep != null) {
                    gpos = make_64(deep.parent.number, deep.local_number);
                    if (tmpl_cntx.min == null || gpos < make_64(tmpl_cntx.min.parent.number, tmpl_cntx.min.local_number)) {
                        tmpl_cntx.min = deep;
                    }
                    if (tmpl_cntx.max == null || gpos > make_64(tmpl_cntx.max.parent.number, tmpl_cntx.max.local_number)) {
                        tmpl_cntx.max = deep;
                    }
                }
            }

            Cohort it = new CohortIterator();
            if ((test.pos & ContextualTest.POS_DEP_PARENT) != 0 && ((test.pos & ContextualTest.POS_DEP_GLOB) != 0)) {
                it = depAncestorIters.get(ci_depths.get(5)+1);
            }
            else if ((test.pos & POS_DEP_PARENT) != 0) {
                it = depParentIters.get(ci_depths.get(3)+1);
            }
            else if ((test.pos & POS_DEP_GLOB) != 0) {
                it = depDescendentIters.get(ci_depths.get(4)+1);
            }
            else if ((test.pos & (POS_DEP_CHILD | POS_DEP_SIBLING)) != 0) {
                Cohort nc = runDependencyTest(sWindow, cohort, test, deep, origin, 0);
                if (nc != null) {
                    cohort = nc;
                    retval = true;
                    sWindow = cohort.parent;
                }
                else {
                    retval = false;
                }
                if ((test.pos & POS_NONE) != 0) {
                    retval = !retval;
                }
            }
            else if ((test.pos & (POS_LEFT_PAR | POS_RIGHT_PAR)) != 0) {
                Cohort nc = runParenthesisTest(sWindow, cohort, test, deep, origin);
                if (nc  != null) {
                    cohort = nc;
                    retval = true;
                }
                else {
                    retval = false;
                }
            }
            else if ((test.pos & POS_RELATION) != 0) {
                Cohort nc = runRelationTest(sWindow, cohort, test, deep, origin);
                if (nc != null) {
                    cohort = nc;
                    retval = true;
                }
                else {
                    retval = false;
                }
                if ((test.pos & POS_NONE) != 0) {
                    retval = !retval;
                }
            }
            else if ((test.pos & POS_BAG_OF_TAGS) != 0) {
                boolean match = doesSetMatchReading(sWindow.bag_of_tags, test.target, true);
                if (!match && (test.pos & (POS_SPAN_BOTH | POS_SPAN_LEFT | POS_SPAN_RIGHT)) != 0) {
                    SingleWindow left = sWindow.previous, right = sWindow.next;
                    while (left != null || right != null) {
                        if (left != null && (test.pos & (POS_SPAN_BOTH | POS_SPAN_LEFT)) != 0) {
                            match = doesSetMatchReading(left.bag_of_tags, test.target, true);
                            left = left.previous;
                        }
                        else {
                            left = null;
                        }
                        if (right != null && (test.pos & (POS_SPAN_BOTH | POS_SPAN_RIGHT)) != 0) {
                            match = doesSetMatchReading(right.bag_of_tags, test.target, true);
                            right = right.next;
                        }
                        else {
                            right = null;
                        }
                        if (match) {
                            break;
                        }
                    }
                }
                if ((test.pos & POS_NOT) != 0) {
                    match = !match;
                }
                if (match) {
                    if (test.linked != null) {
                        cohort = runContextualTest(sWindow, position, test.linked, deep, origin);
                    }
                }
                else {
                    retval = false;
                }
            }
            else if (test.offset == 0 && ((test.pos & (POS_SCANFIRST | POS_SCANALL)) != 0)) {
                SingleWindow right, left;
                int rpos, lpos;

                right = left = sWindow;
                rpos = lpos = pos;

                int rvs = 0;
                if ((test.pos & POS_SELF) != 0) {
                    cohort = runSingleTest(cohort, test, rvs, retval, deep, origin);
                    if (!retval && (rvs & TRV_BREAK_DEFAULT) != 0) {
                        rvs &= ~(TRV_BREAK | TRV_BREAK_DEFAULT);
                    }
                }
                if ((rvs & TRV_BREAK) !=0 && retval) {
                    return gotACohort(cohort, retval, test, sWindow);
                }

                for (int i = 1; left != null || right != null; ++i) {
                    if (left != null) {
                        rvs = 0;
                        List<Object> elem = runSingleTest(left, lpos - i, test, rvs, retval, deep, origin);
                        rvs = (int) elem.get(0);
                        retval = (boolean) elem.get(1);
                        cohort = (Cohort) elem.get(2);
                        if ((rvs & TRV_BREAK) !=0 && retval) {
                            return gotACohort(cohort, retval, test, sWindow);
                        }
                        else if ((rvs & TRV_BREAK) != 0) {
                            left = null;
                            if ((test.pos & POS_NOT) != 0) {
                                right = null;
                            }
                        }
                        else if (lpos - i == 0) {
                            if ((test.pos & (ContextualTest.POS_SPAN_BOTH | ContextualTest.POS_SPAN_LEFT)) != 0 || always_span) {
                                left = left.previous;
                                if (left != null) {
                                    lpos = i + left.cohorts.size();
                                }
                            }
                            else {
                                left = null;
                            }
                        }
                    }
                    if (right != null) {
                        rvs = 0;
                        List<Object> elem = runSingleTest(left, lpos - i, test, rvs, retval, deep, origin);
                        rvs = (int) elem.get(0);
                        retval = (boolean) elem.get(1);
                        cohort = (Cohort) elem.get(2);
                        if ((rvs & TRV_BREAK) != 0 && retval) {
                            return gotACohort(cohort, retval, test, sWindow);
                        }
                        else if ((rvs & TRV_BREAK) != 0) {
                            right = null;
                            if ((test.pos & POS_NOT) != 0) {
                                left = null;
                            }
                        }
                        else if (rpos + i == right.cohorts.size() - 1) {
                            if ((test.pos & (POS_SPAN_BOTH | POS_SPAN_RIGHT)) != 0 || always_span) {
                                right = right.next;
                                rpos = (-i) - 1;
                            }
                            else {
                                right = null;
                            }
                        }
                    }
                }
            }
            else if (test.offset < 0) {
                it = topologyLeftIters[ci_depths.get(1)++];
            }
            else if (test.offset > 0) {
                it = topologyRightIters[ci_depths[2]++];
            }
            else {
                it = cohortIterators[ci_depths[0]++];
            }

            if (it) {
                it.reset(cohort, test, always_span);
                Cohort nc = null;
                int rvs = 0;
                int seen = 0;
                if ((test.pos & POS_SELF) != 0 && ((test.pos & MASK_POS_LORR) == 0) || ((test.pos & POS_DEP_PARENT)  != 0 && (test.pos & POS_DEP_GLOB) == 0)) {
                    ++seen;
                    assert(position < orgSWin.cohorts.size());
                    Cohort self = orgSWin.cohorts.get(position);
                    nc = runSingleTest(self, test, rvs, retval, deep, origin);
                    if (!retval && (rvs & TRV_BREAK_DEFAULT) != 0) {
                        rvs &= ~(TRV_BREAK | TRV_BREAK_DEFAULT);
                    }
                }
                if ((rvs & TRV_BREAK) == 0) {
                    Cohort current = cohort;
                    for (; !Objects.equals(it, new CohortIterator()); ++it) {
                        ++seen;
                        if ((test.pos & POS_LEFT) != 0 && less_Cohort(current, it)) {
                            nc = null;
                            retval = false;
                            break;
                        }
                        if ((test.pos & POS_RIGHT) != 0 && !less_Cohort(current, it)) {
                            nc = null;
                            retval = false;
                            break;
                        }
                        nc = runSingleTest(it, test, rvs, retval, deep, origin);
                        if ((test.pos & POS_ALL) != 0 && !retval) {
                            nc = null;
                            break;
                        }
                        if ((test.pos & POS_NONE) != 0 && retval) {
                            nc = null;
                            break;
                        }
                        if ((rvs & TRV_BREAK) != 0) {
                            break;
                        }
                        current = it;
                    }
                }
                if (seen == 0) {
                    retval = false;
                }
                if (!retval && (test.pos & ContextualTest.POS_NONE) != 0) {
                    retval = true;
                    nc = cohort;
                }
                cohort = nc;
            }
        }
        return null;
    }

    private Cohort runParenthesisTest(SingleWindow sWindow, Cohort cohort, ContextualTest test, Cohort deep, Cohort origin) {

    }

    private Cohort runDependencyTest(SingleWindow sWindow, Cohort cohort, ContextualTest test, Cohort deep, Cohort origin, int i) {


    }

    private Cohort runRelationTest(SingleWindow sWindow, Cohort current, ContextualTest test, Cohort deep, Cohort origin) {
        if ((current.type & CT_RELATED) == 0 || current.relations.isEmpty()) {
            return null;
        }

        // Recursion may happen, so can't be static
        // C++ CohortSet rels;
        SortedVector<Cohort> rels = new SortedVector<>(Comparator.comparingInt((Cohort c) -> c.local_number)
                .thenComparingInt(c -> c.parent.number));
        int regexgrpz = context_stack.getLast().regexgrp_ct;

        Tag rtag = grammar.single_tags.get(test.relation);
        while ((rtag.type & T_VARSTRING) != 0) {
            rtag = generateVarstringTag(rtag);
        }

        if (rtag.hash == grammar.tag_any) {
            for (Map.Entry<Long, SortedVector<Long>> riter : current.relations.entrySet()) {
                for (long citer : riter.getValue().get()) {
                    Cohort it = sWindow.parent.cohort_map.get(citer);
                    if (it != null) {
                        rels.insert(it);
                    }
                }
            }
        }
        else if ((rtag.type & T_REGEXP) != 0) {
            int caps = rtag.regexp.namedGroups().size();
            for (Map.Entry<Long, SortedVector<Long>> riter : current.relations.entrySet()) {
                for (long citer : riter.getValue().get()) {
                    Cohort it = sWindow.parent.cohort_map.get(citer);
                    if (it != null && doesTagMatchRegexp(riter.getKey(), rtag, caps != 0) != 0) {
                        rels.insert(it);
                        context_stack.getLast().regexgrp_ct = Math.min(context_stack.getLast().regexgrp_ct, regexgrpz + caps);
                    }
                }
            }
        }
        else {
            SortedVector<Long> riter = current.relations.get(rtag.hash);
            if (riter != null) {
                for (long citer : riter.get()) {
                    Cohort it = sWindow.parent.cohort_map.get(citer);
                    if (it != null) {
                        rels.insert(it);
                    }
                }
            }
        }

        if ((test.pos & POS_LEFT) != 0) {
            SortedVector<Cohort> tmp = new SortedVector<>(Comparator.comparingInt((Cohort c) -> c.local_number)
                    .thenComparingInt(c -> c.parent.number));
            for(int i=0; i<rels.lowerBound(current); i++){
                tmp.insert(rels.get().get(i));
            }
            rels = tmp;
        }
        if ((test.pos & POS_RIGHT) != 0) {
            SortedVector<Cohort> tmp = new SortedVector<>(Comparator.comparingInt((Cohort c) -> c.local_number)
                    .thenComparingInt(c -> c.parent.number));
            for(int i=0; i<rels.lowerBound(current); i++){
                tmp.insert(rels.get().get(i));
            }
            rels = tmp;
        }
        if ((test.pos & POS_SELF) != 0) {
            rels.insert(current);
        }
        if ((test.pos & POS_LEFTMOST) != 0 && !rels.empty()) {
            Cohort c = rels.front();
            rels.clear();
            rels.insert(c);
        }
        if ((test.pos & POS_RIGHTMOST) != 0 && !rels.empty()) {
            Cohort c = rels.back();
            rels.clear();
            rels.insert(c);
        }

        Cohort rv = null;
        for (Cohort iter : rels.get()) {
            int rvs = 0;
            boolean retval = false;

            runSingleTest(iter, test, rvs, retval, deep, origin);
            if ((test.pos & POS_ALL) != 0) {
                if (!retval) {
                    break;
                }
                else {
                    rv = iter;
                }
            }
            else if (retval) {
                rv = iter;
                break;
            }
        }

        if (rv == null) {
            context_stack.getLast().regexgrp_ct = regexgrpz;
        }
        return rv;
    }

    private Cohort getCohortInWindow(SingleWindow sWindow, int position, ContextualTest test, int pos) {
        Cohort cohort = null;
        pos = position + test.offset;
        // ToDo: (NOT*) and (*C) tests can be cached
        if ((test.pos & POS_ABSOLUTE) != 0 && (test.pos & (POS_SPAN_LEFT|POS_SPAN_RIGHT)) != 0) {
            if (sWindow.previous != null && (test.pos & POS_SPAN_LEFT) != 0) {
                sWindow = sWindow.previous;
            }
            else if (sWindow.next != null && (test.pos & POS_SPAN_RIGHT) != 0) {
                sWindow = sWindow.next;
            }
            else {
                return cohort;
            }
        }
        if ((test.pos & POS_ABSOLUTE) != 0) {
            if (test.offset < 0) {
                pos = sWindow.cohorts.size() + test.offset;
            }
            else {
                pos = test.offset;
            }
        }
        if (pos >= 0) {
            if (pos >= sWindow.cohorts.size() && (test.pos & (POS_SPAN_RIGHT | POS_SPAN_BOTH)) != 0
                    && sWindow.next != null) {
                sWindow = sWindow.next;
                pos = 0;
            }
        }
        else {
            if ((test.pos & (POS_SPAN_LEFT | POS_SPAN_BOTH)) != 0 && sWindow.previous != null) {
                sWindow = sWindow.previous;
                pos = sWindow.cohorts.size() - 1;
            }
        }
        if (pos >= 0 && pos < sWindow.cohorts.size()) {
            cohort = sWindow.cohorts.get(pos);
        }
        return cohort;
    }

    private Cohort runContextualTest_tmpl(SingleWindow sWindow, int position, ContextualTest test, ContextualTest tmpl,
                                          Cohort cdeep, Cohort origin) {
        Cohort min = tmpl_cntx.min;
        Cohort max = tmpl_cntx.max;
        boolean in_template = tmpl_cntx.in_template;
        tmpl_cntx.in_template = true;
        if (test.linked != null) {
            tmpl_cntx.linked.addLast(test.linked);
        }

        long orgpos = tmpl.pos;
        int orgoffset = tmpl.offset;
        Long orgcbar = tmpl.cbarrier;
        Long orgbar = tmpl.barrier;
        if ((test.pos & POS_TMPL_OVERRIDE) != 0) {
            tmpl.pos = test.pos;
            tmpl.pos &= ~(POS_NEGATE | POS_NOT | POS_JUMP);
            tmpl.offset = test.offset;
            if (test.offset != 0 && (test.pos & (POS_SCANFIRST | POS_SCANALL | POS_ABSOLUTE)) == 0) {
                tmpl.pos |= POS_SCANALL;
            }
            if (test.cbarrier != 0) {
                tmpl.cbarrier = test.cbarrier;
            }
            if (test.barrier != 0) {
                tmpl.barrier = test.barrier;
            }
        }
        Cohort cohort = runContextualTest(sWindow, position, tmpl, cdeep, origin);
        if ((test.pos & POS_TMPL_OVERRIDE) != 0) {
            tmpl.pos = orgpos;
            tmpl.offset = orgoffset;
            tmpl.cbarrier = orgcbar;
            tmpl.barrier = orgbar;
            if (cohort != null && cdeep != null && test.offset != 0 && !posOutputHelper(sWindow, position, test, cohort, cdeep)) {
                cohort = null;
            }
        }

        if (test.linked != null) {
            tmpl_cntx.linked.removeLast();
        }
        if (cohort == null) {
            tmpl_cntx.min = min;
            tmpl_cntx.max = max;
            tmpl_cntx.in_template = in_template;
        }

        return cohort;
    }

    private boolean posOutputHelper(SingleWindow sWindow, int position, ContextualTest test,
                                    Cohort cohort, Cohort cdeep) {
        boolean good = false;
        Cohort[] cs = {
                cohort,
                cdeep,
                cohort,
                cdeep,
        };

        if (tmpl_cntx.min != null) {
            cs[2] = tmpl_cntx.min;
        }
        if (tmpl_cntx.max != null) {
            cs[3] = tmpl_cntx.max;
        }

        List<Cohort> csl = new ArrayList<>(Arrays.stream(cs).toList());
        // C++ std::sort(cs, cs + 4, compare_Cohort());
        csl.sort(Comparator.comparingInt((Cohort c) -> c.local_number).thenComparingInt(c -> c.parent.number));

        // If the override included * or @, don't care about offsets
        if ((test.pos & (POS_SCANFIRST | POS_SCANALL | POS_ABSOLUTE)) != 0) {
            good = true;
        }
        else {
            // ...otherwise, positive offsets need to match the leftmost of entry/exit
            if (test.offset > 0 && cs[0].local_number - position == test.offset) {
                good = true;
            }
            // ...and, negative offsets need to match the rightmost of entry/exit
		else if (test.offset < 0 && cs[3].local_number - position == test.offset) {
                good = true;
            }
        }
        if ((test.pos & (POS_SPAN_BOTH | POS_SPAN_LEFT | POS_SPAN_RIGHT)) == 0 && cdeep.parent != sWindow) {
            good = false;
        }
        if ((test.pos & POS_PASS_ORIGIN) == 0) {
            if (test.offset < 0 && cs[3].local_number > position) {
                good = false;
            }
		else if (test.offset > 0 && cs[0].local_number < position) {
                good = false;
            }
        }
        return good;
    }

    private static Cohort getJ_new(ContextualTest test) {
        Cohort j = null;
        if (test.jump_pos == JUMP_MARK) {
            j = get_mark();
        }
        else if (test.jump_pos == JUMP_ATTACH) {
            j = get_attach_to().cohort;
        }
        else if (test.jump_pos == JUMP_TARGET) {
            for (RuleContext it : context_stack.reversed()) {
                if (it.is_with) {
                    j = it.target.cohort;
                }
            }
        }
        else {
            if (context_stack.size() > 1) {
                RuleContext ctx = context_stack.get(context_stack.size() - 2);
                if (ctx.context.size() >= test.jump_pos) {
                    j = ctx.context.get(test.jump_pos - 1);
                }
            }
        }
        return j;
    }

    /* GrammarApplication_runGrammar.cpp */

    Reading initEmptyCohort(Cohort cCohort) {
        Reading cReading = alloc_reading(cCohort);
        if (allow_magic_readings) {
            cReading.baseform = makeBaseFromWord(cCohort.wordform).hash;
        }
        else {
            cReading.baseform = cCohort.wordform.hash;
        }
        insert_if_exists(cReading.parent.possible_sets, grammar.sets_any);
        addTagToReading(cReading, cCohort.wordform);
        cReading.noprint = true;
        cCohort.appendReading(cReading);
        ++numReadings;
        return cReading;
    }

    void adopt_variables(SingleWindow cSWindow, Map<Long, Long> variables_set,
                         Set<Long> variables_rem, SortedVector<Long> variables_output){
        cSWindow.variables_set.putAll(variables_set);
        variables_set.clear();
        cSWindow.variables_rem.addAll(variables_rem);
        variables_rem.clear();
        cSWindow.variables_output.insertAll(variables_output.get());
        variables_output.clear();
    }

    SingleWindow binary_maybe_window(SingleWindow cSWindow, SingleWindow lSWindow) {
        if (fmt_output == CG3SF_BINARY) {
            cSWindow = gWindow.allocAppendSingleWindow();
            initEmptySingleWindow(cSWindow);
            lSWindow = cSWindow;
        }
        return lSWindow;
    };

    public void runGrammarOnText(InputStream input, PrintStream output) throws IOException {

        if (input == null) {
            System.err.print("Error: Input is null - nothing to parse!\n");
            System.exit(1);
        }

        InputFile input_file = new InputFile(input);
        if (input_file.eof()) {
            System.err.print("Error: Input is empty - nothing to parse!\n");
            System.exit(1);
        }

        if (output == null) {
            System.err.print("Error: Output is null - cannot write to nothing!\n");
            System.exit(1);
        }

        if (grammar == null) {
            System.err.print("Error: No grammar provided - cannot continue! Hint: call setGrammar() first.\n");
            System.exit(1);
        }

        if (grammar.delimiters == null || grammar.delimiters.empty()) {
            if (grammar.soft_delimiters == null || grammar.soft_delimiters.empty()) {
                System.err.printf("Warning: No soft or hard delimiters defined in grammar. Hard limit of %d cohorts may break windows in unintended places.\n", hard_limit);
            }
            else {
                System.err.printf("Warning: No hard delimiters defined in grammar. Soft limit of %d cohorts may break windows in unintended places.\n", soft_limit);
            }
        }

        String line;
        char[] cleaned;
        boolean ignoreinput = false;
        boolean did_soft_lookback = false;
        boolean is_deleted = false;
        List<Reading> readings;

        index();

        int resetAfter = ((num_windows + 4) * 2 + 1);
        int lines = 0;

        SingleWindow cSWindow = null;
        Cohort cCohort = null;
        Reading cReading = null;

        SingleWindow lSWindow = null;
        Cohort lCohort = null;
        Reading lReading = null;

        gWindow.window_span = num_windows;

        Map<Long, Long> variables_set = new HashMap<>();
        Set<Long> variables_rem = new HashSet<>();
        SortedVector<Long> variables_output = new SortedVector<>();

        List<Pair<Integer, Reading>> indents;
        Map<Reading, List<Tag>>  all_mappings = new HashMap<>();

        ux_stripBOM(input_file);
        lSWindow = cSWindow = binary_maybe_window(cSWindow, lSWindow);

        while (!input_file.eof()) {
            ++lines;
            int packoff = get_line_clean(line, cleaned, input_file);

            // Trim trailing whitespace
            while (cleaned[0] && ISSPACE(cleaned[packoff - 1])) {
                cleaned[packoff - 1] = 0;
                --packoff;
            }
            if (ignoreinput) {
			    goto istext;
            }
            if (cleaned[0] == '"' && cleaned[1] == '<') {
                char[] space = cleaned;
                if (space[0] == '"' && space[1] == '<') {
                    ++space;
                    SKIPTO_NOSPAN(space, '"');
                    while (*space && space[-1] != '>') {
                        ++space;
                        SKIPTO_NOSPAN(space, '"');
                    }
                    SKIPTOWS(space, 0, true, true);
                    --space;
                }
                if (space[0] != '"' || space[-1] != '>') {
                    System.err.printf("Warning: %S on line %d looked like a cohort but wasn't - treated as text.\n", cleaned[0], numLines);
                    System.err.flush();
				goto istext;
                }
                space[1] = 0;

                if (cCohort != null && cCohort.readings.isEmpty()) {
                    initEmptyCohort(cCohort);
                }
                if (cSWindow != null && cSWindow.cohorts.size() >= soft_limit && grammar.soft_delimiters != null && !did_soft_lookback) {
                    did_soft_lookback = true;
                    for (Cohort c : cSWindow.cohorts.reversed()) {
                        if (doesSetMatchCohortNormal(c, grammar.soft_delimiters.number)) {
                            did_soft_lookback = false;
                            Cohort cohort = delimitAt(cSWindow, c);
                            cSWindow = cohort.parent.next;
                            if (cCohort != null) {
                                cCohort.parent = cSWindow;
                            }
                            if (verbosity_level > 0) {
                                System.err.printf("Warning: Soft limit of %d cohorts reached at line %d but found suitable soft delimiter in buffer.\n", soft_limit, numLines);
                                System.err.flush();
                            }
                            break;
                        }
                    }
                }
                if (cCohort != null && cSWindow.cohorts.size() >= soft_limit && grammar.soft_delimiters != null &&
                        doesSetMatchCohortNormal(cCohort, grammar.soft_delimiters.number)) {
                    if (verbosity_level > 0) {
                        System.err.printf("Warning: Soft limit of %d cohorts reached at line %d but found suitable soft delimiter.\n", soft_limit, numLines);
                        System.err.flush();
                    }
                    for (Reading iter : cCohort.readings) {
                        addTagToReading(iter, endtag);
                    }

                    splitAllMappings(all_mappings, cCohort, true);
                    cSWindow.appendCohort(cCohort);
                    cCohort.line_number = numLines;
                    lSWindow = cSWindow;
                    cSWindow = null;
                    cCohort = null;
                    ++numCohorts;
                    did_soft_lookback = false;
                }
                if (cCohort != null && (cSWindow.cohorts.size() >= hard_limit ||
                        (dep_delimit == 0 && grammar.delimiters != null &&
                                doesSetMatchCohortNormal(cCohort, grammar.delimiters.number)))) {
                    if (!is_conv && cSWindow.cohorts.size() >= hard_limit) {
                        System.err.printf("Warning: Hard limit of %d cohorts reached at cohort %S (#%d) on line %d - forcing break.\n",
                                hard_limit, cCohort.wordform.tag, numCohorts, numLines);
                        System.err.flush();
                    }
                    for (Reading iter : cCohort.readings) {
                        addTagToReading(iter, endtag);
                    }

                    splitAllMappings(all_mappings, cCohort, true);
                    cSWindow.appendCohort(cCohort);
                    cCohort.line_number = numLines;
                    lSWindow = cSWindow;
                    cSWindow = null;
                    cCohort = null;
                    ++numCohorts;
                    did_soft_lookback = false;
                }
                if (cSWindow == null) {
                    // ToDo: Refactor to allocate SingleWindow, Cohort, and Reading from their containers
                    cSWindow = gWindow.allocAppendSingleWindow();
                    initEmptySingleWindow(cSWindow);

                    lSWindow = cSWindow;
                    cCohort = null;
                    ++numWindows;
                    did_soft_lookback = false;
                }
                if (cCohort != null && cSWindow != null) {
                    splitAllMappings(all_mappings, cCohort, true);
                    cSWindow.appendCohort(cCohort);
                }
                if (gWindow.next.size() > num_windows + 1) {
                    gWindow.shuffleWindowsDown();
                    runGrammarOnWindow();
                    if (numWindows % resetAfter == 0) {
                        resetIndexes();
                    }
                    if (verbosity_level > 0) {
                        System.err.printf("Progress: L:%d, W:%d, C:%d, R:%d\r", lines, numWindows, numCohorts, numReadings);
                        System.err.flush();
                    }
                }
                if (cSWindow.all_cohorts.size() == 1) {
                    adopt_variables(cSWindow, variables_set, variables_rem, variables_output);
                }
                cCohort = alloc_cohort(cSWindow);
                cCohort.global_number = gWindow.cohort_counter++;
                cCohort.wordform = addTag(cleaned[0]);
                lCohort = cCohort;
                lReading = null;
                indents.clear();
                ++numCohorts;
                cCohort.line_number = numLines;

                space += 2;
                if (space[0]) {
                    cCohort.wread = alloc_reading(cCohort);
                    addTagToReading(cCohort.wread, cCohort.wordform);
                    while (space[0]) {
                        SKIPWS(space, 0, 0, true);
                        int n = space;
                        if (n == '"') {
                            ++n;
                            SKIPTO_NOSPAN(n, '"');
                        }
                        SKIPTOWS(n, 0, true, true);
                        n[0] = 0;
                        Tag tag = addTag(space);
                        addTagToReading(cCohort.wread, tag);
                        space = ++n;
                    }
                }
            }
            else if (cleaned[0] == ' ' && cleaned[1] == '"' && cCohort != null) {
                is_deleted = false;
                readings = cCohort.readings;

                got_reading:
                // Count current indent level
                int indent = 0;
                while (ISSPACE(line[indent])) {
                    ++indent;
                }
                while (!indents.isEmpty() && indent <= indents.getLast().first) {
                    indents.removeLast();
                }
                if (!indents.isEmpty() && indent > indents.getLast().first) {
                    if (indents.getLast().second.next != null) {
                        System.err.printf("Warning: Sub-reading %S on line %u will be ignored and lost as each reading currently only can have one sub-reading.\n", &cleaned[0], numLines);
                        System.err.flush();
                        cReading = null;
                        continue;
                    }
                    cReading = indents.getLast().second.allocateReading(indents.getLast().second.parent);
                    indents.getLast().second.next = cReading;
                }
                else {
                    cReading = alloc_reading(cCohort);
                }
                insert_if_exists(cReading.parent.possible_sets, grammar.sets_any);
                addTagToReading(cReading, cCohort.wordform);

                char space = &cleaned[1];
                char base = space;
                if (space == '"') {
                    ++space;
                    SKIPTO_NOSPAN(space, '"');
                    SKIPTOWS(space, 0, true, true);
                    --space;
                }

                // Retry without escaping, to catch baseforms that have \ before the last "
                if (space != '"') {
                    space = base;
                    ++space;
                    SKIPTO_NOSPAN_RAW(space, '"');
                    SKIPTOWS(space, 0, true, true);
                    --space;
                }

                // This does not consider wordforms as invalid readings since chained CG-3 may produce such
                if (space != '"') {
                    System.err.printf("Warning: %S on line %d looked like a reading but wasn't - treated as text.\n", cleaned[0], numLines);
                    System.err.flush();
                    if (!indents.isEmpty() && indents.back().second->next == cReading) {
                        indents.back().second->next = null;
                    }
                    free_reading(cReading);
                    if (is_deleted) {
                        cleaned.insert(cleaned.begin(), ';');
                        line.insert(line.begin(), ';');
                    }
				goto istext;
                }

                cReading.deleted = is_deleted;

                while (space && (space = u_strchr(space, ' ')) != 0) {
                    space[0] = 0;
                    ++space;
                    if (base && base[0]) {
                        Tag tag = addTag(base);
                        if ((tag.type & T_MAPPING) != 0 || tag.tag.charAt(0) == grammar.mapping_prefix) {
                            tag.type |= T_MAPPING;
                            all_mappings.get(cReading).addLast(tag);
                        }
                        else {
                            addTagToReading(cReading, tag);
                        }
                    }
                    base = space;
                    if (space == '"') {
                        ++space;
                        SKIPTO_NOSPAN(space, '"');
                    }
                }
                if (base && base[0]) {
                    Tag tag = addTag(base);
                    if ((tag.type & T_MAPPING) != 0 || tag.tag.charAt(0) == grammar.mapping_prefix) {
                        tag.type |= T_MAPPING;
                        all_mappings.get(cReading).addLast(tag);
                    }
                    else {
                        addTagToReading(cReading, tag);
                    }
                }
                if (cReading.baseform == 0) {
                    System.err.printf("Warning: Line %d had no valid baseform.\n", numLines);
                    System.err.flush();
                }
                if (indents.isEmpty() || indent <= indents.getLast().first) {
                    cCohort.appendReading(cReading, readings);
                }
                else {
                    boolean iter = all_mappings.containsKey(cReading);
                    if (iter) {
                        List<Tag> iter_second = all_mappings.get(cReading);
                        while (iter_second.size() > 1) {
                            System.err.printf("Warning: Sub-reading mapping %S on line %d will be discarded.\n", iter_second.getLast().tag, numLines);
                            System.err.flush();
                            iter_second.removeLast();
                        }
                        splitMappings(iter_second, cCohort, cReading, true);
                        all_mappings.remove(cReading);
                    }
                    readings.getLast().rehash();
                }
                indents.addLast(new Pair<>(indent, cReading));
                ++numReadings;

                // Check whether the cohort still belongs to the window, as per --dep-delimit
                if (!is_deleted && dep_delimit != 0 && dep_highest_seen != 0 &&
                        (cCohort.dep_self <= dep_highest_seen || cCohort.dep_self - dep_highest_seen > dep_delimit)) {
                    reflowDependencyWindow(cCohort.global_number);

                    for (Reading iter : cSWindow.cohorts.getLast().readings) {
                        addTagToReading(iter, endtag);
                    }

                    cSWindow = gWindow.allocAppendSingleWindow();
                    initEmptySingleWindow(cSWindow);

                    cSWindow.variables_set = variables_set;
                    variables_set.clear();
                    cSWindow.variables_rem = variables_rem;
                    variables_rem.clear();
                    cSWindow.variables_output = variables_output;
                    variables_output.clear();

                    lSWindow = cSWindow;
                    ++numWindows;
                    did_soft_lookback = false;
                    dep_highest_seen = 0;

                    if (grammar.has_bag_of_tags) {
                        // This is slow and not 100% correct as it doesn't remove the tags from the previous window
                        cCohort.parent = cSWindow;
                        for (Reading rit : cCohort.readings) {
                            reflowReading(rit);
                        }
                    }
                }
            }
            else if (pipe_deleted && cleaned[0] == ';' && cleaned[1] == ' ' && cleaned[2] == '"' && cCohort != null) {
                is_deleted = true;
                readings = cCohort.deleted;
                cleaned.erase(cleaned.begin());
                line.erase(line.begin());
			goto got_reading;
            }
            else {
                if (cleaned[0] == ' ' && cleaned[1] == '"') {
                    if (verbosity_level > 0) {
                        System.err.printf("Warning: %S on line %u looked like a reading but there was no containing cohort - treated as plain text.\n", &cleaned[0], numLines);
                        System.err.flush();
                    }
                }
                istext:
                if (line[0]) {
                    boolean is_cmd = false;
                    if (Objects.equals(Arrays.toString(cleaned), STR_CMD_FLUSH)) {
                        if (verbosity_level > 0) {
                            System.err.printf("Info: FLUSH encountered on line %d. Flushing...\n", numLines);
                        }
                        is_cmd = true;

                        SingleWindow backSWindow = gWindow.back();
                        if (backSWindow != null) {
                            backSWindow.flush_after = true;
                        }

                        if (cCohort != null && cSWindow != null) {
                            splitAllMappings(all_mappings, cCohort, true);
                            cSWindow.appendCohort(cCohort);
                            if (cCohort.readings.isEmpty()) {
                                initEmptyCohort(cCohort);
                            }
                            for (Reading iter : cCohort.readings) {
                                addTagToReading(iter, endtag);
                            }
                        }
                        cReading = lReading = null;
                        cCohort = lCohort = null;
                        cSWindow = lSWindow = null;

                        while (!gWindow.next.isEmpty()) {
                            gWindow.shuffleWindowsDown();
                            runGrammarOnWindow();
                            if (numWindows % resetAfter == 0) {
                                resetIndexes();
                            }
                            if (verbosity_level > 0) {
                                System.err.printf("Progress: L:%d, W:%d, C:%d, R:%d\r", lines, numWindows, numCohorts, numReadings);
                                System.err.flush();
                            }
                        }
                        gWindow.shuffleWindowsDown();
                        while (!gWindow.previous.isEmpty()) {
                            SingleWindow tmp = gWindow.previous.getFirst();
                            printSingleWindow(tmp, output);
                            free_swindow(tmp);
                            gWindow.previous.remove(gWindow.previous.getFirst());
                        }

                        if (backSWindow == null) {
                            printStreamCommand(new StringBuilder(STR_CMD_FLUSH), output);
                        }
                        line[0] = 0;
                        variables.clear();
                        output.flush();
                        System.err.flush();
                        System.out.flush();
                    }
				else if (Objects.equals(Arrays.toString(cleaned), STR_CMD_IGNORE)) {
                        if (verbosity_level > 0) {
                            System.err.printf("Info: IGNORE encountered on line %d. Passing through all input...\n", numLines);
                        }
                        is_cmd = true;
                        ignoreinput = true;
                        printStreamCommand(new StringBuilder(STR_CMD_IGNORE), output);
                        line[0] = 0;
                    }
				else if (Objects.equals(Arrays.toString(cleaned), STR_CMD_RESUME)) {
                        if (verbosity_level > 0) {
                            System.err.printf("Info: RESUME encountered on line %d. Resuming CG...\n", numLines);
                        }
                        is_cmd = true;
                        ignoreinput = false;
                        printStreamCommand(new StringBuilder(STR_CMD_RESUME), output);
                        line[0] = 0;
                    }
				else if (Objects.equals(Arrays.toString(cleaned), STR_CMD_EXIT)) {
                        if (verbosity_level > 0) {
                            System.err.printf("Info: EXIT encountered on line %d. Exiting...\n", numLines);
                        }
                        is_cmd = true;
                        printStreamCommand(new StringBuilder(STR_CMD_EXIT), output);
					goto CGCMD_EXIT;
                    }
				else if (u_strncmp(&cleaned[0], STR_CMD_SETVAR.data(), SI32(STR_CMD_SETVAR.size())) == 0) {
                        //u_fprintf(ux_stderr, "Info: SETVAR encountered on line %u.\n", numLines);
                        is_cmd = true;
                        cleaned[packoff - 1] = 0;
                        line[0] = 0;

                        char[] s = cleaned[STR_CMD_SETVAR.size()];
                        char[] c = u_strchr(s, ',');
                        char[] d = u_strchr(s, '=');
                        if (c == 0 && d == 0) {
                            Tag tag = addTag(s);
                            variables_set.put(tag.hash, grammar.tag_any);
                            variables_rem.erase(tag.hash);
                            variables_output.insert(tag.hash);
                            if (cSWindow == null) {
                                variables.put(tag.hash, grammar.tag_any);
                            }
                        }
                        else {
                            long a = 0;
                            long b = 0;
                            while (c || d) {
                                if (d && (d < c || c == null)) {
                                    d[0] = 0;
                                    if (!s[0]) {
                                        System.err.printf("Warning: SETVAR on line %d had no identifier before the =! Defaulting to identifier *.\n", numLines);
                                        a = grammar.tag_any;
                                    }
                                    else {
                                        a = addTag(s).hash;
                                    }
                                    if (c) {
                                        c[0] = 0;
                                        s = c + 1;
                                    }
                                    if (!d[1]) {
                                        System.err.printf("Warning: SETVAR on line %d had no value after the =! Defaulting to value *.\n", numLines);
                                        b = grammar.tag_any;
                                    }
                                    else {
                                        b = addTag(d + 1).hash;
                                    }
                                    if (!c) {
                                        d = null;
                                        s = null;
                                    }
                                    variables_set.put(a, b);
                                    variables_rem.remove(a);
                                    variables_output.insert(a);
                                }
                                else if (c && (c < d || d == null)) {
                                    c[0] = 0;
                                    if (!s[0]) {
                                        System.err.printf("Warning: SETVAR on line %d had no identifier after the ,! Defaulting to identifier *.\n", numLines);
                                        a = grammar.tag_any;
                                    }
                                    else {
                                        a = addTag(s).hash;
                                    }
                                    s = c_idx + 1;
                                    variables_set.put(a, grammar.tag_any);
                                    variables_rem.remove(a);
                                    variables_output.insert(a);
                                }
                                if (s) {
                                    c = u_strchr(s, ',');
                                    d = u_strchr(s, '=');
                                    if (c == null && d == null) {
                                        a = addTag(s).hash;
                                        variables_set.put(a, grammar.tag_any);
                                        variables_rem.remove(a);
                                        variables_output.insert(a);
                                        s = null;
                                    }
                                }
                            }
                        }
                    }
				else if (u_strncmp(&cleaned[0], STR_CMD_REMVAR, STR_CMD_REMVAR.size())) == 0) {
                        //u_fprintf(ux_stderr, "Info: REMVAR encountered on line %u.\n", numLines);
                        is_cmd = true;
                        cleaned[packoff - 1] = 0;
                        line[0] = 0;

                        char s = cleaned[STR_CMD_REMVAR.length()];
                        char c = u_strchr(s, ',');
                        long a = 0;
                        while (c && *c) {
                            c[0] = 0;
                            if (s[0]) {
                                a = addTag(s).hash;
                                variables_set.remove(a);
                                variables_rem.add(a);
                                variables_output.insert(a);
                            }
                            s = c + 1;
                            c = u_strchr(s, ',');
                        }
                        if (s && s[0]) {
                            a = addTag(s).hash;
                            variables_set.erase(a);
                            variables_rem.add(a);
                            variables_output.insert(a);
                        }
                    }

                    if (line[0]) {
                        if (lSWindow && lCohort && testStringAgainst(line, text_delimiters)) {
                            lSWindow.text_post += line[0];

                            for (Reading iter : cCohort.readings) {
                                addTagToReading(iter, endtag);
                            }

                            splitAllMappings(all_mappings, cCohort, true);
                            cSWindow.appendCohort(cCohort);
                            cCohort.line_number = numLines;
                            lSWindow = cSWindow;
                            cSWindow = null;
                            cCohort = null;
                            lCohort = null;
                            ++numCohorts;
                            did_soft_lookback = false;
                        }
                        else if (lCohort != null) {
                            lCohort.text += line;
                        }
                        else if (lSWindow != null) {
                            if (!lSWindow.text_post.isEmpty()) {
                                lSWindow.text_post += line;
                            }
                            else {
                                lSWindow.text += line;
                            }
                        }
                        else if (!is_cmd) {
                            printPlainTextLine(new StringBuilder(line), output);
                        }
                    }
                }
            }
            ++numLines;
            line[0] = cleaned[0] = 0;
        }

        input_eof = true;

        if (cCohort != null && cSWindow != null) {
            splitAllMappings(all_mappings, cCohort, true);
            cSWindow.appendCohort(cCohort);
            if (cCohort.readings.isEmpty()) {
                initEmptyCohort(cCohort);
            }
            for (Reading iter : cCohort.readings) {
                addTagToReading(iter, endtag);
            }
            cReading = null;
            cCohort = null;
            cSWindow = null;
        }
        if (fmt_output == CG3SF_BINARY && !variables_output.empty()) {
            lSWindow = binary_maybe_window(cSWindow, lSWindow);
            adopt_variables(cSWindow, variables_set, variables_rem, variables_output);
        }
        while (!gWindow.next.isEmpty()) {
            gWindow.shuffleWindowsDown();
            runGrammarOnWindow();
            if (verbosity_level > 0) {
                System.err.printf("Progress: L:%d, W:%d, C:%d, R:%d\r", lines, numWindows, numCohorts, numReadings);
                System.err.flush();
            }
        }

        gWindow.shuffleWindowsDown();
        while (!gWindow.previous.isEmpty()) {
            SingleWindow tmp = gWindow.previous.getFirst();
            printSingleWindow(tmp, output);
            free_swindow(tmp);
            gWindow.previous.removeFirst();
        }

        output.flush();

        for (long var : variables_output.get()) {
            Tag key = grammar.single_tags.get(var);
            boolean iter = variables_set.containsKey(var);

            StringBuilder cmd_buf = new StringBuilder();
            if (iter) {
                long iter_second = variables_set.get(var);
                if (iter_second != grammar.tag_any) {
                    Tag value = grammar.single_tags.get(iter_second);
                    cmd_buf.append(STR_CMD_SETVAR).append(key.tag).append("=").append(value.tag).append(">");
                }
                else {
                    cmd_buf.append(STR_CMD_SETVAR).append(key.tag).append(">");
                }
            }
            else {
                cmd_buf.append(STR_CMD_REMVAR).append(key.tag).append(">");
            }
            printStreamCommand(cmd_buf, output);
        }

        CGCMD_EXIT:
        if (verbosity_level > 0) {
            System.err.printf("Did %d lines, %d windows, %d cohorts, %d readings.\n", numLines, numWindows, numCohorts, numReadings);
            System.err.flush();
        }
    }

    private void printStreamCommand(StringBuilder cmdBuf, PrintStream output) {
        output.printf("%S\n", cmdBuf);
    }

    private void reflowReading(Reading reading) {
        reading.tags.clear();
        reading.tags_plain.clear();
        reading.tags_textual.clear();
        reading.tags_numerical.clear();
        reading.tags_bloom.clear();
        reading.tags_textual_bloom.clear();
        reading.tags_plain_bloom.clear();
        reading.mapping = null;
        reading.tags_string = EMPTY;

        insert_if_exists(reading.parent.possible_sets, grammar.sets_any);

        List<Long> tlist;
        tlist = reading.tags_list;

        for (Integer tter : tlist) {
            addTagToReading(reading, tter, false);
        }

        reading.rehash();
    }

    private void splitAllMappings(Map<Reading, List<Tag>> all_mappings, Cohort cohort, boolean mapped) {
        if (all_mappings.isEmpty()) {
            return;
        }
        List<Reading> readings = new ArrayList<>();
        readings = cohort.readings;
        for (Reading reading : readings) {
            boolean iter = all_mappings.containsKey(reading);
            if (!iter) {
                continue;
            }
            List<Tag> iter_second = all_mappings.get(reading);
            splitMappings(iter_second, cohort, reading, mapped);
        }
        // C++ std::sort(cohort.readings.begin(), cohort.readings.end(), Reading::cmp_number);
        cohort.readings.sort(Comparator.comparingInt(Reading::getNumber).thenComparingLong(Reading::getHash));
        if (!grammar.reopen_mappings.empty()) {
            for (Reading reading : cohort.readings) {
                if (reading.mapping != null && grammar.reopen_mappings.count(reading.mapping.hash) != 0) {
                    reading.mapped = false;
                }
            }
        }
        all_mappings.clear();
    }

    void initEmptySingleWindow(SingleWindow cSWindow) {
            Cohort cCohort = alloc_cohort(cSWindow);
            cCohort.global_number = gWindow.cohort_counter++;
            cCohort.wordform = tag_begin;

            Reading cReading = alloc_reading(cCohort);
            cReading.baseform = begintag;
            insert_if_exists(cReading.parent.possible_sets, grammar.sets_any);
            addTagToReading(cReading, begintag);

            cCohort.appendReading(cReading);
            cSWindow.appendCohort(cCohort);
    }

    /* GrammarApplication_runRules.cpp */

    int RV_NOTHING = 1;
    int RV_SOMETHING = 2;
    int RV_DELIMITED = 4;
    int RV_TRACERULE = 8;

    void runGrammarOnWindow() {
        SingleWindow current = gWindow.current;
        did_final_enclosure = false;

        variables.putAll(current.variables_set);

        for (long vit : current.variables_rem) {
            variables.remove(vit);
        }
        variables.put(mprefix_key, mprefix_value);

        if (has_dep) {
            reflowDependencyWindow();
            if (!input_eof && !gWindow.next.isEmpty() && gWindow.next.getLast().cohorts.size() > 1) {
                for (Cohort cohort : gWindow.next.getLast().cohorts) {
                    gWindow.dep_window.put(cohort.global_number, cohort);
                }
            }
        }
        if (has_relations) {
            reflowRelationWindow();
        }

        if (!grammar.parentheses.isEmpty()) {
            label_scanParentheses:
            for(Cohort c : current.cohorts.reversed()) {
                if (c.is_pleft == 0) {
                    continue;
                }
                boolean p = grammar.parentheses.containsKey(c.is_pleft);
                if (p) {
                    int right = c.base();
                    --right;
                    boolean found = false;
                    List<Cohort> encs = new ArrayList<>();
                    for (; right != -1; ++right) {
                        Cohort s = right;
                        encs.addLast(s);
                        if (s.is_pright == p.second) {
                            found = true;
                            break;
                        }
                    }
                    if (found) {
                        Cohort left = c.base();
                        --left;
                        int lc = left.local_number;
                        ++right;
                        for (; right != -1; ++right) {
						*left = *right;
                            (*left).local_number = lc;
                            ++lc;
                            ++left;
                        }
                        if (verbosity_level > 0) {
                            System.err.printf("Info: Wrapped enclosure between lines %d to %d\n", encs.getFirst().line_number, encs.getLast().line_number);
                        }
                        current.cohorts = current.cohorts.subList(0, current.cohorts.size() - encs.size());
                        int idxEc = current.all_cohorts.subList(encs.getFirst().local_number, current.all_cohorts.size()).indexOf(encs.getFirst());
                        Cohort ec = encs.getFirst();
                        --idxEc;
                        do {
                            ++idxEc;
                            encs.getFirst().type |= CT_ENCLOSED;
                            ++(ec.enclosed);
                        } while (ec != encs.getLast());
                        current.has_enclosures = true;
					continue label_scanParentheses;
                    }
                }
            }
        }

        par_left_tag = 0;
        par_right_tag = 0;
        par_left_pos = 0;
        par_right_pos = 0;
        int pass = 0;

        label_runGrammarOnWindow_begin:
        while (!gWindow.previous.isEmpty() && gWindow.previous.size() > num_windows) {
            SingleWindow tmp = gWindow.previous.getFirst();
            printSingleWindow(tmp, System.out);
            free_swindow(tmp);
            gWindow.previous.remove(gWindow.previous.getFirst());
        }

        rule_hits.clear();
        index_ruleCohort_no.clear();
        current = gWindow.current;
        indexSingleWindow(current);
        current.hit_external.clear();
        gWindow.rebuildCohortLinks(); // ToDo: Hack. This can be done better...

        ++pass;
        if (pass > 1000) {
            System.err.printf("Warning: Endless loop detected before input line %d. Window contents was:", numLines);
            String tag;
            for (int i = 1; i < current.cohorts.size(); ++i) {
                Tag t = current.cohorts.get(i).wordform;
                tag = t.tag.substring(2, t.tag.length() - 2);
                System.err.printf(" %S", tag);
            }
            System.err.print("\n");
            System.err.flush();
            return;
        }

        if (trace_encl) {
            int hitpass = Integer.MAX_VALUE - pass;
            for (Cohort c : current.cohorts) {
                for (Reading rit : c.readings) {
                    rit.hit_by.addLast(hitpass);
                }
            }
        }

        int rv = runGrammarOnSingleWindow(current);
        if ((rv & RV_DELIMITED) != 0) {
		continue label_runGrammarOnWindow_begin;
        }

        label_unpackEnclosures:
        if (current.has_enclosures) {
            int nc = current.all_cohorts.size();
            for (int i = 0; i < nc; ++i) {
                Cohort c = current.all_cohorts.get(i);
                if (c.enclosed == 1) {
                    int la = i;
                    for (; la > 0; --la) {
                        if ((current.all_cohorts.get(la - 1).type & (CT_ENCLOSED | CT_REMOVED | CT_IGNORED)) == 0) {
                            --la;
                            break;
                        }
                    }
                    int ni = current.all_cohorts.get(la).local_number;

                    int ra = i;
                    int ne = 0;
                    for (; ra < nc; ++ra) {
                        if ((current.all_cohorts.get(ra).type & (CT_ENCLOSED | CT_REMOVED | CT_IGNORED)) == 0) {
                            break;
                        }
                        --(current.all_cohorts.get(ra).enclosed);
                        if (current.all_cohorts.get(ra).enclosed == 0) {
                            current.all_cohorts.get(ra).type &= ~CT_ENCLOSED;
                            ++ne;
                        }
                    }

                    // current.cohorts.resize(current.cohorts.size() + ne, nullptr);
                    for (int j = current.cohorts.size() - 1; j > ni + ne; --j) {
                        current.cohorts.add(j, current.cohorts.get(j - ne));
                        current.cohorts.get(j).local_number = j;
                        current.cohorts.set(j - ne, null);
                    }
                    for (int j = 0; i < ra; ++i) {
                        if (current.all_cohorts.get(i).enclosed == 0) {
                            current.cohorts.set(ni + j + 1, current.all_cohorts.get(i));
                            current.cohorts.get(ni + j + 1).local_number = ni + j + 1;
                            current.cohorts.get(ni + j + 1).parent = current;
                            ++j;
                        }
                    }
                    par_left_tag = current.all_cohorts.get(la + 1).is_pleft;
                    par_right_tag = current.all_cohorts.get(ra - 1).is_pright;
                    if (verbosity_level > 0) {
                        System.err.printf("Info: Unwrapped enclosure between lines %d to %d\n",
                                current.all_cohorts.get(la + 1).line_number, current.all_cohorts.get(ra - 1).line_number);
                    }
                    par_left_pos = ni + 1;
                    par_right_pos = ni + ne;
                    if ((rv & RV_TRACERULE) != 0) {
					continue label_unpackEnclosures;
                    }
				continue label_runGrammarOnWindow_begin;
                }
            }
            if (!did_final_enclosure) {
                par_left_tag = 0;
                par_right_tag = 0;
                par_left_pos = 0;
                par_right_pos = 0;
                did_final_enclosure = true;
                if ((rv & RV_TRACERULE) != 0) {
				goto label_unpackEnclosures;
                }
			goto label_runGrammarOnWindow_begin;
            }
        }

        boolean should_reflow = false;
        for (int i = current.all_cohorts.size(); i > 0; --i) {
            Cohort cohort = current.all_cohorts.get(i - 1);
            if ((cohort.type & CT_IGNORED) != 0) {
                for (int ins = i; ins > 0; --ins) {
                    if ((current.all_cohorts.get(ins - 1).type & (CT_REMOVED | CT_ENCLOSED | CT_IGNORED)) == 0) {
                        current.cohorts.add(current.all_cohorts.get(ins - 1).local_number + 1, cohort);
                        cohort.type &= ~CT_IGNORED;
                        current.parent.cohort_map.put(cohort.global_number, cohort);
                        should_reflow = true;
                        break;
                    }
                }
            }
        }
        if (should_reflow) {
            for (int i = 0; i < current.cohorts.size(); ++i) {
                current.cohorts.get(i).local_number = i;
            }
            reflowDependencyWindow();
        }
    }

    private void printSingleWindow(SingleWindow tmp, PrintStream out) {
        printSingleWindow(tmp, out, false);
    }

    private void printSingleWindow(SingleWindow window, PrintStream output, boolean profiling) {
        for (long var : window.variables_output.get()) {
            Tag key = grammar.single_tags.get(var);
            boolean iter = window.variables_set.containsKey(var);
            StringBuilder cmd_buf = new StringBuilder();
            if (iter) {
                long iter_second = window.variables_set.get(var);
                if (iter_second != grammar.tag_any) {
                    Tag value = grammar.single_tags.get(iter_second);
                    cmd_buf.append(STR_CMD_SETVAR).append(key.tag).append("=").append(value.tag).append(">");
                }
                else {
                    cmd_buf.append(STR_CMD_SETVAR).append(key.tag).append(">");
                }
            }
            else {
                cmd_buf.append(STR_CMD_REMVAR).append(key.tag).append(">");
            }
            printStreamCommand(cmd_buf, output);
        }

        if (!window.text.isEmpty() && window.text.find_first_not_of(ws) != -1) {
            printPlainTextLine(new StringBuilder(window.text), output);
        }

        for (Cohort cohort : window.all_cohorts) {
            printCohort(cohort, output, profiling);
        }

        if (!window.text_post.isEmpty() && window.text_post.find_first_not_of(ws) != -1) {
            printPlainTextLine(new StringBuilder(window.text_post), output);
        }

        if (window.flush_after) {
            printStreamCommand(new StringBuilder(STR_CMD_FLUSH), output);
        }
        output.flush();
    }

    private void printCohort(Cohort cohort, PrintStream output, boolean profiling) {
        if (cohort.local_number == 0) {
            if (!cohort.text.isEmpty() && cohort.text.find_first_not_of(ws) != -1) {
                printPlainTextLine(new StringBuilder(cohort.text), output);
                if (!ISNL(cohort.text.charAt(cohort.text.length()-1))) {
                    output.print('\n');
                }
            }

            if (profiling && cohort == rule_target) {
                output.print("# RULE TARGET END\n");
            }
            return;
        }

        if (profiling && cohort == rule_target) {
            output.print("# RULE TARGET BEGIN\n");
        }

        if (!cohort.wblank.isEmpty()) {
            printPlainTextLine(new StringBuilder(cohort.wblank), output);
            if (!ISNL(cohort.wblank.charAt(cohort.wblank.length()-1))) {
                output.print('\n');
            }
        }

        if ((cohort.type & CT_REMOVED) != 0) {
            if (!trace || trace_no_removed) {
                if (!cohort.text.isEmpty() && cohort.text.find_first_not_of(ws) != -1) {
                    printPlainTextLine(new StringBuilder(cohort.text), output);
                    if (!ISNL(cohort.text.charAt(cohort.text.length()-1))) {
                        output.print('\n');
                    }
                }

                if (profiling && cohort == rule_target) {
                    output.print("# RULE TARGET END\n");
                }
                return;
            }
            output.print(';');
            output.print(' ');
        }
        output.printf("%S", cohort.wordform.tag);
        if (cohort.wread != null) {
            for (long tter : cohort.wread.tags_list) {
                if (tter == cohort.wordform.hash) {
                    continue;
                }
			Tag tag = grammar.single_tags.get(tter);
                output.printf(" %S", tag.tag);
            }
        }
        output.print('\n');

        if (!profiling) {
            cohort.unignoreAll();

            if (!split_mappings) {
                mergeMappings(cohort);
            }
        }

        // C++ std::sort(cohort->readings.begin(), cohort->readings.end(), Reading::cmp_number);
        cohort.readings.sort(Comparator.comparingLong(a -> a.hash));
        for (Reading rter1 : cohort.readings) {
            printReading(rter1, output);
        }
        if (trace && !trace_no_removed) {
            cohort.delayed.sort(Comparator.comparingLong(a -> a.hash));
            // C++ std::sort(cohort->delayed.begin(), cohort->delayed.end(), Reading::cmp_number);
            for (Reading rter3 : cohort.delayed) {
                printReading(rter3, output);
            }
            cohort.deleted.sort(Comparator.comparingLong(a -> a.hash));
            // C++ std::sort(cohort->deleted.begin(), cohort->deleted.end(), Reading::cmp_number);
            for (Reading rter2 : cohort.deleted) {
                printReading(rter2, output);
            }
        }
    }

    private void printReading(Reading reading, PrintStream output) {
        printReading(reading, output, 1);
    }

    private void printReading(Reading reading, PrintStream output, int sub) {
        if (reading.noprint) {
            return;
        }

        if (reading.deleted) {
            if (!trace) {
                return;
            }
            output.print(';');
        }

        for (int i = 0; i < sub; ++i) {
            output.print('\t');
        }

        if (reading.baseform != 0) {
            output.printf("%S", grammar.single_tags.get(reading.baseform).tag);
        }

        SortedVector<Long> unique = new SortedVector<>();
        List<Tag> mappings = new ArrayList<>();

        for (long tter : reading.tags_list) {
            if ((!show_end_tags && tter == endtag) || tter == begintag) {
                continue;
            }
            if (tter == reading.baseform || tter == reading.parent.wordform.hash) {
                continue;
            }
            if (unique_tags) {
                if (unique.find(tter) != -1) {
                    continue;
                }
                unique.insert(tter);
            }
            Tag tag = grammar.single_tags.get(tter);
            if ((tag.type & T_DEPENDENCY) != 0 && has_dep && !dep_original) {
                continue;
            }
            if ((tag.type & T_RELATION) != 0 && has_relations) {
                continue;
            }
            if ((tag.type & T_MAPPING) != 0) {
                // Move mappings to the end
                mappings.addLast(tag);
                continue;
            }
            output.printf(" %S", tag.tag);
        }
        for (Tag tag : mappings) {
            output.printf(" %S", tag.tag);
        }

        if (has_dep && (reading.parent.type & CT_REMOVED) == 0) {
            if (reading.parent.dep_self == 0) {
                reading.parent.dep_self = reading.parent.global_number;
            }
            Cohort pr = reading.parent;
            if (reading.parent.dep_parent != DEP_NO_PARENT) {
                if (reading.parent.dep_parent == 0) {
                    pr = reading.parent.parent.cohorts.getFirst();
                }
                else if (gWindow.cohort_map.containsKey(reading.parent.dep_parent)) {
                    pr = gWindow.cohort_map.get(reading.parent.dep_parent);
                }
            }

            char[] local_utf_pattern = { ' ', '#', '%', 'u', '→', '%', 'u', 0 };
            char[] pattern = new char[]{ ' ', '#', '%', 'u', '-', '>', '%', 'u', 0 };
            if (unicode_tags) {
                pattern = local_utf_pattern;
            }
            if (dep_absolute) {
                output.printf(Arrays.toString(pattern), reading.parent.global_number, pr.global_number);
            }
            else if (!dep_has_spanned) {
                output.printf(Arrays.toString(pattern),
                        reading.parent.local_number,
                        pr.local_number);
            }
            else {
                pattern = span_pattern_latin;
                if (unicode_tags) {
                    pattern = span_pattern_utf;
                }
                if (reading.parent.dep_parent == DEP_NO_PARENT) {
                    output.printf(Arrays.toString(pattern),
                            reading.parent.parent.number,
                            reading.parent.local_number,
                            reading.parent.parent.number,
                            reading.parent.local_number);
                }
                else {
                    output.printf(Arrays.toString(pattern),
                            reading.parent.parent.number,
                            reading.parent.local_number,
                            pr.parent.number,
                            pr.local_number);
                }
            }
        }

        if (print_ids || (reading.parent.type & CT_RELATED) != 0) {
            output.printf(" ID:%d", reading.parent.global_number);
            if (!reading.parent.relations.isEmpty()) {
                for (Map.Entry<Long, SortedVector<Long>> miter : reading.parent.relations.entrySet()) {
                    for (long siter : miter.getValue().get()) {
                        boolean it = grammar.single_tags.containsKey(miter.getKey());
                        Tag it_v = grammar.single_tags.get(miter.getKey());
                        if (!it) {
                            // BUG C++ original it = grammar->single_tags.find(miter.first);
                            it_v = grammar.single_tags.get(miter.getKey());
                        }
                        output.printf(" R:%S:%d", it_v.tag, siter);
                    }
                }
            }
        }

        if (trace) {
            for (int iter_hb : reading.hit_by) {
                output.print(' ');
                printTrace(output, iter_hb);
            }
        }

        output.print('\n');

        if (reading.next != null) {
            reading.next.deleted = reading.deleted;
            printReading(reading.next, output, sub + 1);
        }
    }

    private void mergeReadings(List<Reading> readings) {
        Map<Long, Pair<Integer, Reading>> mapped = new HashMap<>(readings.size());
        Map<Long, List<Reading>> mlist = new HashMap<>(readings.size());

        for (Reading r : readings) {
            Long hp = r.hash_plain, hplain = r.hash_plain;
            if (ordered) {
                hp = hplain = r.tags_string_hash;
            }
            int nm = 0;
            if (trace) {
                for (int iter_hb : r.hit_by) {
                    hp = hash_value(iter_hb, hp);
                }
            }
            if (r.mapping != null) {
                ++nm;
            }
            Reading sub = r.next;
            while (sub != null) {
                if (ordered) {
                    hp = hash_value(sub.tags_string_hash, hp);
                    hplain = hash_value(sub.tags_string_hash, hplain);
                }
                else {
                    hp = hash_value(sub.hash_plain, hp);
                    hplain = hash_value(sub.hash_plain, hplain);
                }
                if (trace) {
                    for (int iter_hb : sub.hit_by) {
                        hp = hash_value(iter_hb, hp);
                    }
                }
                if (sub.mapping != null) {
                    ++nm;
                }
                sub = sub.next;
            }
            if (mapped.count(hplain)) {
                if (mapped.get(hplain).first != 0 && nm == 0) {
                    r.deleted = true;
                }
                else if (mapped.get(hplain).first != nm && mapped.get(hplain).first == 0) {
                    mapped.get(hplain).second.deleted = true;
                }
            }
            mapped.put(hplain, new Pair<>(nm, r));
            mlist.get(hp + nm).addLast(r);
        }

        if (mlist.size() == readings.size()) {
            return;
        }

        readings.clear();
        List<Reading> order = new ArrayList<>();

        for (Map.Entry<Long, List<Reading>> miter : mlist.entrySet()) {
		    List<Reading> clist = miter.getValue();
            Reading nr = alloc_reading(clist.getFirst());
            if (nr.mapping != null) {
                erase(nr.tags_list, nr.mapping.hash);
            }
            for (Reading iter1 : clist) {
                if (iter1.mapping != null && nr.tags_list.contains(iter1.mapping.hash)) {
                    nr.tags_list.addLast(iter1.mapping.hash);
                }
                free_reading(iter1);
            }
            order.addLast(nr);
        }

        order.sort(Comparator.comparingLong(a -> a.hash));
        // C++ std::sort(order.begin(), order.end(), Reading::cmp_number);
        for(int i=0; i<order.size(); i++){
            readings.add(i, order.get(i));
        }
    }

    private void mergeMappings(Cohort cohort) {
        mergeReadings(cohort.readings);
        if (trace) {
            mergeReadings(cohort.deleted);
            mergeReadings(cohort.delayed);
        }
    }

    private void reflowRelationWindow() {
        reflowRelationWindow(0);
    }

    private void reflowRelationWindow(long max){
        if (max == 0 && !input_eof && !gWindow.next.isEmpty() && gWindow.next.getLast().cohorts.size() > 1) {
            max = gWindow.next.getLast().cohorts.getFirst().global_number;
        }

        Cohort cohort = gWindow.current.cohorts.get(1);
        while (cohort.prev != null) {
            cohort = cohort.prev;
        }

        for (; cohort != null; cohort = cohort.next) {
            if (max != 0 && cohort.global_number >= max) {
                break;
            }

            for (Map.Entry<Long, SortedVector<Long>> rel: cohort.relations_input.entrySet()) {
                SortedVector<Long> newrel = ss_u32sv.get().value();

                for (long target : rel.getValue().get()) {
                    boolean it = gWindow.relation_map.containsKey(target);
                    if (it) {
                        long it_second = gWindow.relation_map.get(target);
                        cohort.relations.get(rel.getKey()).insert(it_second);
                    }
                    else {
                        newrel.insert(target);
                    }
                }

                // Defer missing relations for later
                /* if (newrel.empty()) { TODO revisar
                    cohort.relations_input.remove(rel.getKey());
                }
                else {
                    rel.getValue() = newrel;
                    ++rel;
                } */
            }
        }
    }

    void indexSingleWindow(SingleWindow current) {
        current.valid_rules.clear();
        current.rule_to_cohorts = current.rule_to_cohorts.subList(0, grammar.rule_by_number.size());
        for (SortedVector<Cohort> cs : current.rule_to_cohorts) {
            cs.clear();
        }

        for (Cohort c : current.cohorts) {
            for (long psit = 0; psit < c.possible_sets.size(); ++psit) {
                // C++ if (c.possible_sets.test(psit) == false) {
                if (!c.possible_sets.get((int) psit)) {
                    continue;
                }
                boolean rules_it = grammar.rules_by_set.containsKey(psit);
                if (!rules_it) {
                    continue;
                }
                for (int rsit : grammar.rules_by_set.get(psit)) {
                    updateRuleToCohorts(c, rsit);
                }
            }
        }
    }

    private boolean doesWordformsMatch(Tag cword, Tag rword) {
        if (rword != null && rword != cword) {
            if ((rword.type & T_REGEXP) != 0) {
                return doesTagMatchRegexp(cword.hash, rword) != 0;
            }
            else if ((rword.type & T_CASE_INSENSITIVE) != 0) {
                return doesTagMatchIcase(cword.hash, rword) != 0;
            }
            else {
                return false;
            }
        }
        return true;
    }

    private boolean updateRuleToCohorts(Cohort c, int rsit) {
        // Check whether this rule is in the allowed rule list from cmdline flag --rule(s)
        if (!valid_rules.empty() && !valid_rules.contains(rsit)) {
            return false;
        }
        SingleWindow current = c.parent;
	    Rule r = grammar.rule_by_number.get(rsit);
        if (!doesWordformsMatch(c.wordform, r.wordform)) {
            return false;
        }
        if (current.rule_to_cohorts.size() < rsit+1) {
            indexSingleWindow(current);
        }
        SortedVector<Cohort> cohortset = current.rule_to_cohorts.get(rsit);
        cohortset.insert(c);
        return current.valid_rules.add(rsit);

    }

    private Reading get_sub_reading(Reading tr, int sub_reading) {
        if (sub_reading == 0) {
            return tr;
        }

        if (sub_reading == GSR_ANY) {
            // If there aren't any sub-readings, the primary reading is the same as the amalgamation of all readings
            if (tr.next == null) {
                return tr;
            }
            subs_any.addLast(new Reading((Cohort) null));
            Reading reading;
		    reading = tr;
            reading.next = null;
            while (tr.next != null) {
                tr = tr.next;
                reading.tags_list.addLast((long) 0);
                reading.tags_list.addAll(tr.tags_list);
                for (Long tag : tr.tags.get()) {
                    reading.tags.insert(tag);
                    reading.tags_bloom.insert(tag);
                }
                for (Long tag : tr.tags_plain.get()) {
                    reading.tags_plain.insert(tag);
                    reading.tags_plain_bloom.insert(tag);
                }
                for (Long tag : tr.tags_textual.get()) {
                    reading.tags_textual.insert(tag);
                    reading.tags_textual_bloom.insert(tag);
                }
                reading.tags_numerical.putAll(tr.tags_numerical);
                if (tr.mapped) {
                    reading.mapped = true;
                }
                if (tr.mapping != null) {
                    reading.mapping = tr.mapping;
                }
                if (tr.matched_target) {
                    reading.matched_target = true;
                }
                if (tr.matched_tests) {
                    reading.matched_tests = true;
                }
            }
            reading.rehash();
            return reading;
        }

        if (sub_reading > 0) {
            for (int i = 0; i < sub_reading && tr != null; ++i) {
                tr = tr.next;
            }
        }
        else{
            int ntr = 0;
            Reading ttr = tr;
            while (ttr != null) {
                ttr = ttr.next;
                --ntr;
            }
            assert tr != null;
            if (tr.next == null) {
                tr = null;
            }
            for (int i = ntr; i < sub_reading && tr != null ; ++i) {
                tr = tr.next;
            }
        }
        return tr;
    }

    private int runGrammarOnSingleWindow(SingleWindow current) {
        return 0;
    }

    private List<Tag> getTagList(SetGrammar theSet, List<Tag> theTags) {
        return getTagList(theSet, theTags, false);
    }

    private List<Tag> getTagList(SetGrammar theSet, List<Tag> theTags, boolean unif_mode) {
        if (theSet.type == ST_SET_UNIFY) {
            SortedVector<Long> usets = (context_stack.getLast().unif_sets).get(theSet.number);
            SetGrammar pSet = grammar.sets_list.get(theSet.sets.getFirst().intValue());
            for (long iter : pSet.sets) {
                if (usets.count(iter) != 0) {
                    getTagList(grammar.sets_list.get((int) iter), theTags);
                }
            }
        }
        else if (theSet.type == ST_TAG_UNIFY) {
            for (long iter : theSet.sets) {
                getTagList(grammar.sets_list.get((int) iter), theTags, true);
            }
        }
        else if (!theSet.sets.isEmpty()) {
            for (long iter : theSet.sets) {
                getTagList(grammar.sets_list.get((int) iter), theTags, unif_mode);
            }
        }
        else if (unif_mode) {
            Map<Long, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = context_stack.getLast().unif_tags;
            Map.Entry<Tag, TagTrie.TrieNodeT> iter = unif_tags.get(theSet.number);
            if (iter != null) {
                trie_getTagList(theSet.trie, theTags, iter);
                trie_getTagList(theSet.trie_special, theTags, iter);
            }
        }
        else {
            trie_getTagList(theSet.trie, theTags);
            trie_getTagList(theSet.trie_special, theTags);
        }
        // Eliminate consecutive duplicates. Not all duplicates, since AddCohort and Append may have multiple readings with repeated tags
        if (theTags != null && theTags.size() > 1) {
            for (int i = 0; i < theTags.size() - 1; ) {
                // Compara el elemento actual con el siguiente (distancia == 1)
                if (Objects.equals(theTags.get(i), theTags.get(i + 1))) {
                    theTags.remove(i + 1); // Borra el duplicado consecutivo
                    // No incrementamos 'i' porque el siguiente elemento se desplazó a la posición i + 1
                } else {
                    i++; // Solo avanzamos si no hubo borrado
                }
            }
        }
        return theTags;
    }

    private List<Tag> getTagList(SetGrammar theSet, boolean unif_mode) {
        List<Tag> theTags = new ArrayList<>();
        getTagList(theSet, theTags, unif_mode);
        return theTags;
    }


}
