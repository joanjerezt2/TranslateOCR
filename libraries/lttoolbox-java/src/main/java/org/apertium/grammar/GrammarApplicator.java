package org.apertium.grammar;

import org.apertium.lttoolbox.Pair;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import static java.lang.Math.floor;
import static java.lang.Math.log10;
import static org.apertium.grammar.Cohort.*;
import static org.apertium.grammar.ContextualTest.*;
import static org.apertium.grammar.Inlines.*;
import static org.apertium.grammar.Options.OPTIONS.*;
import static org.apertium.grammar.Options.options;
import static org.apertium.grammar.ParserHelpers.parseTag;
import static org.apertium.grammar.Reading.alloc_reading;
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
        int options = 0;
        boolean did_test = false;
        boolean matched_target = false;
        boolean matched_tests = false;
        boolean in_barrier = false;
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
        Map<Integer, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = new HashMap<>();
        Map<Integer, SortedVector<Integer>> unif_sets = new HashMap<>();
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
    public List<Integer> sections = new ArrayList<>();
    public IntervalVector valid_rules = new IntervalVector();
    public IntervalVector trace_rules = new IntervalVector();
    public IntervalVector debug_rules = new IntervalVector();
    public Map<Integer, Integer> variables = new HashMap<>();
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

    protected int numLines = 0;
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

    protected int match_single = 0, match_comp = 0, match_sub = 0;
    protected int begintag = 0, endtag = 0, substtag = 0;
    protected Tag tag_begin = null, tag_end = null, tag_subst = null;
    protected int par_left_tag = 0, par_right_tag = 0;
    protected int par_left_pos = 0, par_right_pos = 0;
    protected boolean did_final_enclosure = false;
    protected int mprefix_key = 0, mprefix_value = 0;

    protected TmplContext tmpl_cntx;

    protected List<String> regexgrps_store;
    protected Map<Integer,Integer> regexgrps_z = new HashMap<>();
    protected Map<Integer, String> regexgrps_c = new HashMap<>();
    protected int same_basic = 0;
    protected Cohort rule_target = null;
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
    protected int unif_last_wordform = 0;
    protected int unif_last_baseform = 0;
    protected int unif_last_textual = 0;
    protected Map<Integer, Integer> rule_hits;

    protected ScopedStack<List<Tag>> ss_taglist = new ScopedStack<>(ArrayList::new, List::clear);
    protected static ScopedStack<Map<Integer, Map.Entry<Tag, TagTrie.TrieNodeT>>> ss_utags = new ScopedStack<>(HashMap::new, Map::clear);
    protected static ScopedStack<Map<Integer, SortedVector<Integer>>> ss_usets = new ScopedStack<>(HashMap::new, Map::clear);
    protected ScopedStack<SortedVector<Integer>> ss_u32sv = new ScopedStack<>(SortedVector::new, SortedVector::clear);

    protected Set<Long> index_regexp_yes = new HashSet<>();
    protected Set<Long> index_regexp_no = new HashSet<>();
    protected Set<Long> index_icase_yes = new HashSet<>();
    protected Set<Long> index_icase_no = new HashSet<>();
    protected List<Integer> index_readingSet_yes = new ArrayList<>();
    protected List<Integer> index_readingSet_no = new ArrayList<>();
    protected Set<Integer> index_ruleCohort_no = new HashSet<>();

    // set these to false to break the 2 loops in runSingleRule()
    protected boolean reset_cohorts_for_loop = false;
    protected boolean finish_reading_loop = true;
    protected boolean finish_cohort_loop = true;
    protected boolean in_nested = false;
    protected int used_regex = 0;

    protected static class ST_RETVALS {
        int TRV_BREAK         = 1;
        int TRV_BARRIER       = (1 <<  1);
        int TRV_BREAK_DEFAULT = (1 <<  2);
    }

    Deque<Reading> subs_any = new ArrayDeque<>();

    public GrammarApplicator(PrintStream err) {
        Window gWindow = new Window(this);
    }

    void resetIndexes() {
        for (Integer sv : index_readingSet_yes) {
            index_readingSet_yes.remove(sv);
        }
        for (Integer sv : index_readingSet_no) {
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
        int begintag = tag_begin.hash;
        int endtag = tag_end.hash;
        int substtag = tag_subst.hash;

        char mp = grammar.mapping_prefix;
        int mprefix_key = addTag("_MPREFIX").hash;
        int mprefix_value = addTag(String.valueOf(mp)).hash;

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

    void setTextDelimiter(String rx) {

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
            int numsections = sections.size();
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
        int hash = tag.rehash();
        int seed = 0;
        for (; seed < 10000; ++seed) {
            int ih = hash + seed;
            Map<Tag, Integer> iter;
            if (grammar.single_tags.get(ih) != null) {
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
        int thash = hash_value(txt);
        for (Map.Entry<Integer, Tag> iter_tag : grammar.single_tags.entrySet()) {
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
                for (Map.Entry<Integer, Tag> titer : grammar.single_tags.entrySet()) {
                    if ((titer.getValue().type & T_TEXTUAL) != 0) {
                        continue;
                    }
                    for (Pattern iter : grammar.regex_tags) {
                        // C++ uregex_setText(iter, titer.second->tag.data(), SI32(titer.second->tag.size()), &status);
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
                for (Map.Entry<Integer, Tag> titer : grammar.single_tags.entrySet()){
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
                // TODO GAppSetOpts_ranged(options[TRACE].value.c_str(), trace_rules, false);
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
            // TODO GAppSetOpts_ranged(options[SECTIONS].value.c_str(), sections);
        }
        if (options[RULES.ordinal()].doesOccur) {
            // TODO GAppSetOpts_ranged(options[RULES].value.c_str(), valid_rules);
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
            // TODO GAppSetOpts_ranged(options[DEBUG_RULES].value.c_str(), debug_rules, false);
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
            setTextDelimiter(rx);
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

    ReadingSpec get_attach_to() {
        if (context_stack.isEmpty()) {
            return new ReadingSpec();
        }
        else {
            return context_stack.getLast().attach_to;
        }
    }

    Cohort get_mark() {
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

    boolean check_not_unif_tags(int set, Map.Entry<Tag, TagTrie.TrieNodeT> val) {
        if (context_stack.isEmpty()) return true;
        Map<Integer, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = context_stack.getLast().unif_tags;
        Map.Entry<Tag, TagTrie.TrieNodeT> it = unif_tags.get(set);
        if (it != null) {
            return it != val;
        }
        unif_tags.put(set, null);
        return false;
    }






    Grammar get_grammar() {
        return grammar;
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

    private int test_tag_numerical(Reading reading, Tag tag, Tag itag) {
        int match = 0;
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

    /**
     * Tests whether a given input tag matches a given tag's stored regular expression.
     *
     * @param test The tag to be tested
     * @param tag The tag to test against; only uses the hash and regexp members
     */
    private int doesTagMatchRegexp(int test, Tag tag, boolean bypass_index) {

        int gc = tag.regexp.namedGroups().size();
        int match = 0;
        long ih = ((long) (tag.hash) << 32) | test;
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

    private int doesTagMatchIcase(int test, Tag tag, boolean bypass_index) {
        int match = 0;
        long ih = ((long)(tag.hash) << 32) | test;
        // if (!bypass_index && index_icase_no.contains(ih)) {
        // }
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
    private int doesRegexpMatchLine(Reading reading, Tag tag, boolean bypass_index) {
        int gc = tag.regexp.namedGroups().size();
        int match = 0;
        long ih = ((long)(reading.tags_string_hash) << 32) | tag.hash;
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
     * @param tag The tag to test against; only uses the hash and regexp members
     */
    private int doesRegexpMatchReading(Reading reading, Tag tag, boolean bypass_index) {
        int match = 0;

        // ToDo: Remove for real ordered mode
        if ((tag.type & T_REGEXP_LINE) != 0) {
            return doesRegexpMatchLine(reading, tag, bypass_index);
        }

        // Grammar::reindex() will do a one-time pass to mark any potential matching tag as T_TEXTUAL
        for (int mter : reading.tags_textual) {
            match = doesTagMatchRegexp(mter, tag, bypass_index);
            if (match != 0) {
                break;
            }
        }

        return match;
    }

    Map<Integer, Integer> vars_new(Reading reading, Tag tag){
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
     * @param reading The reading to test
     * @param tag The tag to test against
     * @param unif_mode Used to signal that a parent set was a $$unified set
     */

    int doesTagMatchReading(Reading reading, Tag tag, boolean unif_mode) {
        return doesTagMatchReading(reading, tag, unif_mode, false);
    }

    int doesTagMatchReading(Reading reading, Tag tag, boolean unif_mode, boolean bypass_index) {
        int retval = 0;
        int match = 0;

        if ((tag.type & T_SPECIAL) == 0 || (tag.type & T_FAILFAST) !=0) {
            int itf, ite = -1;
            boolean raw_in = reading.tags_plain_bloom.matches(tag.hash);
            if ((tag.type & T_FAILFAST) != 0) {
                itf = reading.tags_plain.indexOf(tag.plain_hash);
                raw_in = (itf != ite);
            } else if (raw_in) {
                itf = reading.tags_plain.indexOf(tag.hash);
                raw_in = (itf != ite);
            }
            if (raw_in) {
                match = tag.hash;
            }
        } else if ((tag.type & T_SET) != 0) {
            int sh = hash_value(tag.tag.toString());
            sh = grammar.sets_by_name.get(sh);
            match = doesSetMatchReading(reading, sh, bypass_index, unif_mode) ? 1 : 0;
        } else if ((tag.type & T_VARSTRING) != 0) {
            Tag nt = generateVarstringTag(tag);
            match = doesTagMatchReading(reading, nt, unif_mode, bypass_index);
        } else if ((tag.type & T_META) != 0) {
            if (tag.regexp != null && !reading.parent.text.isEmpty()){
                // C++ uregex_setText(tag.regexp, reading.parent->text.data(), SI32(reading.parent->text.size()), &status);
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
            for (int mter : reading.tags_textual) {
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
                for (int mter : reading.tags_textual) {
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
            for (Map.Entry<Integer, Tag> mter : reading.tags_numerical.entrySet()){
                Tag itag = mter.getValue();
                int rv = test_tag_numerical(reading, tag, itag);
                if (rv != 0) {
                    match = rv;
                }
            }
        } else if ((tag.type & (T_VARIABLE | T_LOCAL_VARIABLE)) !=0) {
            Tag key = grammar.single_tags.get(tag.comparison_hash);
            if (key != null) {
                Map<Integer, Integer> vars = vars_new(reading, tag);
                Map.Entry<Integer, Integer> foundEntry = null;
                if ((key.type & T_REGEXP) != 0) {
                    for (Map.Entry<Integer, Integer> kv : vars.entrySet()) {
                        if (doesTagMatchRegexp(kv.getKey(), key, bypass_index) != 0) {
                            foundEntry = kv;
                            break;
                        }
                    }
                    /* C++ it = std::find_if (it, vars.end(), [&](auto & kv) {
                    return doesTagMatchRegexp(kv.first, key, bypass_index);
                    }); */
                } else if ((key.type & T_CASE_INSENSITIVE) != 0) {
                    for (Map.Entry<Integer, Integer> kv : vars.entrySet()) {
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
            int firstTrieHash = theset.trie.firstKey().hash;
            int oiter = reading.tags_plain.lowerBound(firstTrieHash);
            Integer currOHash = reading.tags_plain.at(oiter);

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
    boolean doesSetMatchReading(Reading reading, int set, boolean bypass_index, boolean unif_mode) {
        // Check whether we have previously seen that this set matches or doesn't match this reading.
        // These indexes are cleared every ((num_windows+4)*2+1) windows to avoid memory ballooning.
        // Only 30% of tests get past this.
        // ToDo: This is not good enough...while numeric tags are special, their failures can be indexed.
        if (!bypass_index && !unif_mode) {
            if (index_readingSet_no.get(set) == reading.hash) {
                return false;
            }
            if (index_readingSet_yes.get(set) == reading.hash) {
                return true;
            }
        }

        boolean retval = false;

        // ToDo: Make all places have Set* directly so we don't need to perform this lookup.
	    SetGrammar theset = grammar.sets_list.get(set);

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
            List<Integer> usets = context_stack.getLast().unif_sets.get(theset.number);
            if (usets.isEmpty()) {
			SetGrammar uset = grammar.sets_list.get(theset.sets.getFirst());
			int size = uset.sets.size();
                for (int i = 0; i < size; ++i) {
				SetGrammar tset = grammar.sets_list.get(uset.sets.get(i));
                    if (doesSetMatchReading(reading, tset.number, bypass_index, ((theset.type & ST_TAG_UNIFY) != 0) | unif_mode)) {
                        usets.add(tset.number);
                    }
                }
                retval = !usets.isEmpty();
            }
            // Subsequent times, test whether any of the previously stored sets match the reading
            else {
                SortedVector<Integer> sets = ss_u32sv.get().value();
                for (int usi : usets) {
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
                Map<Integer, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = context_stack.getLast().unif_tags;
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
            index_readingSet_yes.add(set,reading.hash);
        }
        else {
            if ((theset.type & ST_TAG_UNIFY) == 0 && !unif_mode) {
                index_readingSet_no.add(set,reading.hash);
            }
        }

        return retval;
    }

    static boolean doesSetMatchCohort_helper(Cohort cohort, Reading reading, SetGrammar theset, dSMC_Context context) {
        boolean retval = false;
        Map<Integer, Map.Entry<Tag, TagTrie.TrieNodeT>> utags = ss_utags.get().value();
        Map<Integer, SortedVector<Integer>> usets = ss_usets.get().value();
        int orz = (context_stack.isEmpty() ? 0 : context_stack.getLast().regexgrp_ct);

        if (context != null && ((current_rule.flags & Strings.FL_CAPTURE_UNIF) == 0) && (theset.type & ST_CHILD_UNIFY) != 0 && !context_stack.isEmpty()) {
		utags.add(context_stack.getLast().unif_tags);
		usets.add(context_stack.getLast().unif_sets);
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
        if (!retval && context != null && (current_rule.flags & FL_CAPTURE_UNIF) == 0 && (theset.type & ST_CHILD_UNIFY)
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

    static boolean doesSetMatchCohortNormal(Cohort cCohort, int number) {
        return doesSetMatchCohortNormal(cCohort, number, null);
    }

    static boolean doesSetMatchCohortNormal(Cohort cohort, int set, dSMC_Context context){
        boolean retval = false;
        if (!(context == null || ((context.options & (POS_LOOK_DELETED | POS_LOOK_DELAYED | POS_LOOK_IGNORED | POS_NOT))!= 0)
                && (set >= cohort.possible_sets.size() || !cohort.possible_sets.test(set)))) {
            return false;
        }

	    SetGrammar theset = grammar.sets_list.get(set);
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
        if (context != null && ((context.options & POS_LOOK_IGNORED)!=0) {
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
                    if (!reading) {
                        continue;
                    }
                }
                if (!reading.active && context != null && ((context.options & POS_ACTIVE)!=0)) {
                    continue;
                }
                if (reading.active && context != null && ((context.options & POS_INACTIVE)!= 0) {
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
            if (!grammar.sets_any.isEmpty() || set >= grammar.sets_any.size() || !grammar.sets_any.get(set)) {
                boolean was_sub = (context.test != null && (context.test.offset_sub != 0));
                if (!was_sub && set < cohort.possible_sets.size()) {
                    cohort.possible_sets.reset(set);
                }
            }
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

    public int addTagToReading(Reading reading, int utag, boolean rehash){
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
            int pos = -1, mpos = -1;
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
                tmp.remove(mpos, 2);
                if (mode == 'u') {
                    UnicodeString range(tmp, mpos, 1);
                    range.toUpper();
                    tmp.setCharAt(mpos, range[0]);
                }
                else if (mode == 'U') {
                    UnicodeString range(tmp, mpos);
                    range.toUpper();
                    tmp.truncate(mpos);
                    tmp.append(range);
                }
                else if (mode == 'l') {
                    UnicodeString range(tmp, mpos, 1);
                    range.toLower();
                    tmp.setCharAt(mpos, range[0]);
                }
                else if (mode == 'L') {
                    UnicodeString range(tmp, mpos);
                    range.toLower();
                    tmp.truncate(mpos);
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

    public int addTagToReading(Reading reading, int hash){
        return addTagToReading(reading, hash, false);
    }

    public int addTagToReading(Reading reading, Tag tag){
        return addTagToReading(reading, tag, false);
    }

    public int addTagToReading(Reading reading, Tag tag, boolean rehash) {
        if (tag.type == T_VARSTRING) {
            tag = generateVarstringTag(tag);
        }

        BitSet it = grammar.sets_by_tag.get(tag.hash);
        /* if (it != null) {
            reading.parent.possible_sets
            reading.parent.possible_sets.resize(std::max(reading.parent->possible_sets.size(), it->second.size()));
            reading.parent.possible_sets |= it;
        } */
        reading.tags.add(tag.hash);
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
            reading.tags_textual.add(tag.hash);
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
                reading.parent.relations_input.put(tag.comparison_hash,tag.dep_parent);
            }
            if (tag.dep_self != 0) {
                gWindow.relation_map.put(tag.dep_self, reading.parent.global_number);
            }
            has_relations = true;
            reading.parent.setRelated();
        }
        if ((tag.type & T_SPECIAL) == 0) {
            reading.tags_plain.add(tag.hash);
            reading.tags_plain_bloom.insert(tag.hash);
        }
        if (rehash) {
            reading.rehash();
        }

        if (grammar.has_bag_of_tags) {
            Reading bot = reading.parent.parent.bag_of_tags;
            bot.tags.add(tag.hash);
            bot.tags_list.addLast(tag.hash);
            bot.tags_bloom.insert(tag.hash);

            if (tag.type == (T_TEXTUAL | T_WORDFORM | T_BASEFORM)) {
                bot.tags_textual.add(tag.hash);
                bot.tags_textual_bloom.insert(tag.hash);
            }
            if (tag.type == T_NUMERICAL) {
                bot.tags_numerical.put(tag.hash, tag);
            }
            if (reading.baseform != 1 && (tag.type == T_BASEFORM)) {
                bot.baseform = tag.hash;
            }
            if (!(tag.type == T_SPECIAL)) {
                bot.tags_plain.add(tag.hash);
                bot.tags_plain_bloom.insert(tag.hash);
            }
            if (rehash) {
                // bot.rehash();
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
        for (int it : r.tags) {
            Tag tag = grammar.single_tags.get(it);
            if ((tag.type & T_TEXTUAL) != 0) {
                r.tags_textual.add(it);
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
        else if (!gWindow.cohort_map.containsKey(0)) {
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

            gWindow.dep_map.put((long) 0, (long) 0);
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
                            tmp.second.addChild(cohort.dep_self);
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

    void splitMappings(List<Tag> mappings, Cohort cohort, Reading reading, boolean mapped) {
        for (Tag mapping: mappings) {
            Tag tag = mapping;
            while ((tag.type & T_VARSTRING) != 0) {
                tag = generateVarstringTag(tag);
            }
            if ((tag.type & T_MAPPING) == 0 || tag.tag.charAt(0) == grammar.mapping_prefix) {
                addTagToReading(reading, tag);
                mappings.remove(mapping);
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
            int mp = addTagToReading(nr, ttag);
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
        int mp = addTagToReading(reading, tag);
        if (mp != tag.hash) {
            reading.mapping = grammar.single_tags.get(mp);
        }
        else {
            reading.mapping = tag;
        }
    }

    private void delTagFromReading(Reading reading, int utag) {
        reading.tags_list.remove(utag);
        reading.tags.remove(utag);
        reading.tags_textual.remove(utag);
        reading.tags_numerical.remove(utag);
        reading.tags_plain.remove(utag);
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

    public void runGrammarOnText(InputStream input, PrintStream output) throws IOException {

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

        for (int vit : current.variables_rem) {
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
            for(Cohort iter: current.cohorts.reversed()) {
                Cohort c = iter;
                if (c.is_pleft == 0) {
                    continue;
                }
                boolean p = grammar.parentheses.containsKey(c.is_pleft);
                if (p) {
                    int right = iter.base();
                    --right;
                    boolean found = false;
                    List<Cohort> encs;
                    for (; right != -1; ++right) {
                        Cohort s = right;
                        encs.addLast(s);
                        if (s.is_pright == p.second) {
                            found = true;
                            break;
                        }
                    }
                    if (found) {
                        auto left = iter.base();
                        --left;
                        int lc = (*left).local_number;
                        ++right;
                        for (; right != -1; ++right) {
						*left = *right;
                            (*left)->local_number = lc;
                            ++lc;
                            ++left;
                        }
                        if (verbosity_level > 0) {
                            System.err.printf("Info: Wrapped enclosure between lines %d to %d\n", encs.getFirst().line_number, encs.getLast().line_number);
                        }
                        current->cohorts.resize(current->cohorts.size() - encs.size());
                        Cohort ec = std::find(current->all_cohorts.begin() + encs.front()->local_number, current->all_cohorts.end(), encs.front());
                        --ec;
                        do {
                            ++ec;
                            (*ec).type |= CT_ENCLOSED;
                            ++((*ec).enclosed);
                        } while (*ec != encs.getLast());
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
            printSingleWindow(tmp, *ux_stdout);
            free_swindow(tmp);
            gWindow.previous.remove(gWindow.previous.begin());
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
                tag.assign(t.tag.begin() + 2, t.tag.begin() + t.tag.size() - 2);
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

                    // current->cohorts.resize(current->cohorts.size() + ne, nullptr);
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
                        current.cohorts.insert(current->cohorts.begin() + current->all_cohorts[ins - 1]->local_number + 1, cohort);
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

    private int runGrammarOnSingleWindow(SingleWindow current) {
        return 0;
    }

    private List<Tag> getTagList(SetGrammar theSet, List<Tag> theTags) {
        return getTagList(theSet, theTags, false);
    }

    private List<Tag> getTagList(SetGrammar theSet, List<Tag> theTags, boolean unif_mode) {
        if (theSet.type == ST_SET_UNIFY) {
            SortedVector<Integer> usets = (context_stack.getLast().unif_sets).get(theSet.number);
            SetGrammar pSet = grammar.sets_list.get(theSet.sets.getFirst());
            for (int iter : pSet.sets) {
                if (usets.count(iter) != 0) {
                    getTagList(grammar.sets_list.get(iter), theTags);
                }
            }
        }
        else if (theSet.type == ST_TAG_UNIFY) {
            for (int iter : theSet.sets) {
                getTagList(grammar.sets_list.get(iter), theTags, true);
            }
        }
        else if (!theSet.sets.isEmpty()) {
            for (int iter : theSet.sets) {
                getTagList(grammar.sets_list.get(iter), theTags, unif_mode);
            }
        }
        else if (unif_mode) {
            Map<Integer, Map.Entry<Tag, TagTrie.TrieNodeT>> unif_tags = context_stack.getLast().unif_tags;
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
