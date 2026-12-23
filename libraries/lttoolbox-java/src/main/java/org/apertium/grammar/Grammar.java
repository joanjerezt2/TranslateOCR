package org.apertium.grammar;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.apertium.grammar.Inlines.*;
import static org.apertium.grammar.Rule.RULE_FLAGS.RF_CAPTURE_UNIF;
import static org.apertium.grammar.Rule.RULE_FLAGS.RF_KEEPORDER;
import static org.apertium.grammar.SetGrammar.*;
import static org.apertium.grammar.Strings.*;
import static org.apertium.grammar.Strings.Keywords.K_PROTECT;
import static org.apertium.grammar.Tag.*;
import static org.apertium.grammar.TagTrie.*;

/**
 * @author Joan Jerez Torres, ToBeIT
 * @serial GPL 3.0
 * Port to Java language
 */

public class Grammar {

    public boolean has_dep = false;
    public boolean has_bag_of_tags = false;
    public boolean has_relations = false;
    public boolean has_encl_final = false;
    public boolean has_protect = false;
    public boolean is_binary = false;
    public boolean sub_readings_ltr = false;
    public boolean ordered;
    public boolean addcohort_attach;
    public long grammar_size = 0;
    public int num_tags = 0;
    public char mapping_prefix = '@';
    public int lines = 0;
    public int verbosity_level = 0;
    public double total_time = 0;

    String cmdargs;
    String cmdargs_override;

    public List<Tag> single_tags_list = new ArrayList<>();
    public Map<Long, Tag> single_tags = new HashMap<>();

    public List<SetGrammar> sets_list = new ArrayList<>();
    public SortedVector<SetGrammar> sets_all = new SortedVector<>();
    public Map<Long, Long> sets_by_name = new HashMap<>();
    public Map<String, Integer> set_name_seeds = new HashMap<>();
    public Map<Long, SetGrammar> sets_by_contents = new HashMap<>();
    public Map<Integer, Long> set_alias = new HashMap<>();
    public SortedVector<SetGrammar> maybe_used_sets = new SortedVector<>();

    public List<String> static_sets = new ArrayList<>();
    public Set<Pattern> regex_tags = new HashSet<>();
    public SortedVector<Tag> icase_tags = new SortedVector<>(Comparator.comparingLong(tag -> tag.hash));
    Map<Long, ContextualTest> templates = new HashMap<>();
    public Map<Long, ContextualTest> contexts = new HashMap<>();

    public Map<Long, List<Integer>> rules_by_set = new HashMap<>();
    public Map<Long, List<Integer>> rules_by_tag = new HashMap<>();
    public Map<Long, BitSet> sets_by_tag = new HashMap<>();

    public List<Integer> rules_any = new ArrayList<>();
    public BitSet sets_any = null;

    public SetGrammar delimiters;
    public SetGrammar soft_delimiters;
    public SetGrammar text_delimiters;
    public long tag_any = 0;
    public List<Long> preferred_targets = new ArrayList<>();
    public SortedVector<Integer> reopen_mappings = new SortedVector<>();
    public Map<Long, Long> parentheses = new HashMap<>();
    public Map<Long, Long> parentheses_reverse = new HashMap<>();

    public List<Integer> sections = new ArrayList<>();
    public Map<Long, Integer> anchors = new HashMap<>();

    public List<Rule> rule_by_number = new ArrayList<>();
    public List<Rule> before_sections = new ArrayList<>();
    public List<Rule> rules = new ArrayList<>();
    public List<Rule> after_sections = new ArrayList<>();
    public List<Rule> null_section = new ArrayList<>();
    public List<Rule> wf_rules = new ArrayList<>();

    private static final int T_USED = 0;

    public void addSet(SetGrammar to) {
        if (delimiters == null && Objects.equals(to.name, STR_DELIMITSET)) {
            delimiters = to;
        }
        else if (soft_delimiters == null && Objects.equals(to.name, STR_SOFTDELIMITSET)) {
            soft_delimiters = to;
        }
        else if (text_delimiters == null && Objects.equals(to.name, STR_TEXTDELIMITSET)) {
            text_delimiters = to;
        }
        if (verbosity_level > 0 && to.name.charAt(0) == 'T' && to.name.charAt(1) == ':') {
            System.err.printf("Warning: Set name %S looks like a misattempt of template usage on line %d.\n", to.name, to.line);
        }

        if (!to.sets.isEmpty() && !(to.type == (ST_TAG_UNIFY | ST_CHILD_UNIFY | ST_SET_UNIFY))) {
            boolean all_tags = true;
            for (int i = 0; i < to.sets.size(); ++i) {
                if (i > 0 && to.set_ops.get(i - 1) != S_OR) {
                    all_tags = false;
                    break;
                }
                SetGrammar s = getSet(to.sets.get(i));
                if (!s.sets.isEmpty()) {
                    all_tags = false;
                    break;
                }
                if (!s.trie.isEmpty() && !s.trie_special.isEmpty()) {
                    all_tags = false;
                    break;
                }
                if (s.getNonEmpty().size() != 1 || !trie_singular(s.getNonEmpty())) {
                    all_tags = false;
                    break;
                }
            }

            if (all_tags) {
                for (Long i : to.sets) {
                    SetGrammar s = getSet(i);
                    maybe_used_sets.insert(s);
                    List<Tag> tv = trie_getTagList(s.getNonEmpty());
                    if (tv.size() == 1) {
                        addTagToSet(tv.getFirst(), to);
                    }
                    else {
                        boolean special = false;
                        for (Tag tag : tv) {
                            if (tag.type == T_SPECIAL) {
                                special = true;
                                break;
                            }
                        }
                        if (special) {
                            trie_insert(to.trie_special, tv);
                        }
                        else {
                            trie_insert(to.trie, tv);
                        }
                    }
                }
                to.sets.clear();
                to.set_ops.clear();

                to.reindex(this);
                if (verbosity_level > 1 && is_not_internal(to.name)) {
                    System.err.printf("Info: SET %S on line %d changed to a LIST.\n", to.name, to.line);
                    System.err.flush();
                }
            }
        }

        // If there are failfast tags, and if they don't comprise the whole of the set, split the set into Positive - Negative
        if (!to.ff_tags.empty() && to.ff_tags.size() < (to.trie.size() + to.trie_special.size())) {
            SetGrammar positive = allocateSet();
            SetGrammar negative = allocateSet();

            String str;
            str = STR_GPREFIX;
            str += to.name;
            str += '_';
            str += STR_POSITIVE;
            positive.setName(str);
            str = STR_GPREFIX;
            str += to.name;
            str += '_';
            str += STR_NEGATIVE;
            negative.setName(str);

            positive.trie = to.trie; // swap(to->trie);
            positive.trie_special = to.trie_special;

            for (Tag iter : to.ff_tags.get()) {
                TrieNodeT pit = positive.trie_special.get(iter);
                if (pit != null) {
                    if (pit.terminal) {
                        if (pit.trie != null) {
                            trie_delete(pit.trie);
                        }
                        positive.trie_special.remove(iter);
                    }
                }
                Tag tag = new Tag(iter);
                tag.type &= ~T_FAILFAST;
                tag = addTag(tag);
                addTagToSet(tag, negative);
            }

            positive.reindex(this);
            negative.reindex(this);
            addSet(positive);
            addSet(negative);

            to.ff_tags.clear();

            to.sets.addLast(positive.hash);
            to.sets.addLast(negative.hash);
            to.set_ops.addLast(S_MINUS);

            to.reindex(this);
            if (verbosity_level > 1) {
                System.err.printf("Info: LIST %S on line %d was split into two sets.\n", to.name, to.line);
                System.err.flush();
            }
        }

        Long chash = to.rehash();
        if(is_not_internal(to.name)) {
            long nhash = hash_value(to.name);
            if (sets_by_name.containsKey(nhash)) {
                SetGrammar a = sets_by_contents.get(sets_by_name.get(nhash));
                if (a == to || Objects.equals(a.hash, to.hash)) {
                    return;
                }
            }
            if (set_name_seeds.containsKey(to.name)) {
                nhash += set_name_seeds.get(to.name);
            }
            SetGrammar s = sets_by_contents.get(sets_by_name.get(nhash));
            if (!sets_by_name.containsKey(nhash)) {
                sets_by_name.put(nhash, chash);
            }
            else if (chash != s.hash) {
                SetGrammar a = sets_by_contents.get(sets_by_name.get(nhash));
                if (Objects.equals(a.name, to.name)) {
                    System.err.printf("Error: Set %S already defined at line %d. Redefinition attempted at line %d!\n",
                            a.name, a.line, to.line);
                    System.exit(1);
                }
                else {
                    for (int seed = 0; seed < 1000; ++seed) {
                        if (sets_by_name.containsKey(nhash + seed)) {
                            if (verbosity_level > 0 && !is_not_internal(to.name)) {
                                System.err.printf("Warning: Set %S got hash seed %d.\n", to.name, seed);
                                System.err.flush();
                            }
                            set_name_seeds.put(to.name, seed);
                            sets_by_name.put(nhash + seed, chash);
                            break;
                        }
                    }
                }
            }
        }
        if (!sets_by_contents.containsKey(chash)) {
            sets_by_contents.put(chash, to);
        }
        else {
            SetGrammar a = sets_by_contents.get(chash);
            if (a != to) {
                a.reindex(this);
                to.reindex(this);
                if ((a.type & (ST_SPECIAL | ST_TAG_UNIFY | ST_CHILD_UNIFY | ST_SET_UNIFY)) != (to.type &
                        (ST_SPECIAL | ST_TAG_UNIFY | ST_CHILD_UNIFY | ST_SET_UNIFY)) ||
                        a.set_ops.size() != to.set_ops.size() || a.sets.size() != to.sets.size() ||
                        a.trie.size() != to.trie.size() || a.trie_special.size() != to.trie_special.size()) {
                    System.err.printf("Error: Content hash collision between set %S on line %d and %S on line %d!\n",
                            a.name, a.line, to.name, to.line);
                    System.exit(1);
                }
                destroySet(to);
            }
        }
        to = sets_by_contents.get(chash);
    }

    SetGrammar getSet(Long which) {
        SetGrammar iter = sets_by_contents.get(which);
        if (iter != null) {
            return iter;
        }
        else {
            long iter_e = sets_by_name.get(which);
            if (iter_e != -1) {
                SetGrammar citer = sets_by_contents.get(iter_e);
                if (citer != null) {
                    int iter2 = set_name_seeds.get(citer.name);
                    if (iter2 != -1) {
                        return getSet(iter_e + iter2);
                    }
                    else {
                        return citer;
                    }
                }
            }
        }
        return null;
    }

    void appendToSet(SetGrammar to) {
        SetGrammar tset = undefSet(to.name);

        addSet(tset);

        if (!tset.sets.isEmpty()) {
            SetGrammar fset = getSet(tset.sets.getFirst());
            if (fset.name.contains(STR_GPREFIX) || !fset.name.contains(STR_POSITIVE)) {
                SetGrammar ns = allocateSet();
                ns.setName(to.name);
                ns.line = to.line;

                to.setName(sets_by_contents.size() + 1);
                addSet(to);

                ns.sets.addLast(tset.hash);
                ns.sets.addLast(to.hash);
                ns.set_ops.addLast(S_OR);
                to = ns;
            }
            else {
                // This is a set split into (positive - negative), so copy it, append, and re-split
                SetGrammar set = getSet(tset.sets.getFirst());
                Set<List<Tag>> tvs = trie_getTags(set.trie);
                for (List<Tag> tv : tvs) {
                    trie_insert(to.trie, tv);
                }
                tvs = trie_getTags(set.trie_special);
                for (List<Tag> tv : tvs) {
                    trie_insert(to.trie_special, tv);
                }

                set = getSet(tset.sets.get(1));
                List<List<Tag>> tva = new ArrayList<>(2);
                tva.add(trie_getTagList(set.trie));
                tva.add(trie_getTagList(set.trie_special));
                for (List<Tag> tv : tva) {
                    for (Tag t : tv) {
                        Tag tag = new Tag(t);
                        tag.type |= T_FAILFAST;
                        tag = addTag(tag);
                        addTagToSet(tag, to);
                    }
                }
            }
        }
        else {
            Set<List<Tag>> tvs = trie_getTags(tset.trie);
            for (List<Tag> tv : tvs) {
                trie_insert(to.trie, tv);
            }
            tvs = trie_getTags(tset.trie_special);
            for (List<Tag> tv : tvs) {
                trie_insert(to.trie_special, tv);
            }
            to.ff_tags.insertAll(tset.ff_tags.get());
        }

        addSet(to);

        if (Objects.equals(to.name, STR_DELIMITSET)) {
            delimiters = to;
        }
        else if (Objects.equals(to.name, STR_SOFTDELIMITSET)) {
            soft_delimiters = to;
        }
        else if (Objects.equals(to.name, STR_TEXTDELIMITSET)) {
            text_delimiters = to;
        }
    }

    SetGrammar undefSet(String _name) {
        SetGrammar tset = null;

        String[] pfxs = {"$$", "&&", ""};
        String name;
        for (String pfx : pfxs) {
            name = pfx;
            name = name.concat(_name);
            long nhash = hash_value(name);
            tset = getSet(nhash);
            if (tset != null) {
                tset.setName(sets_by_contents.size());
            }

            long snit = set_name_seeds.get(name);
            if (snit != -1) {
                nhash += snit;
                set_name_seeds.remove(name);
            }

            boolean sbnit = sets_by_name.containsKey(nhash);
            if (sbnit) {
                sets_by_name.remove(nhash);
            }
        }
        return tset;
    }

    public SetGrammar allocateSet() {
        SetGrammar ns = new SetGrammar();
        sets_all.insert(ns);
        return ns;
    }

    void destroySet(SetGrammar set) {
        sets_all.erase(set);
    }

    private void addSetToList(SetGrammar s) {
        if (s.number == 0) {
            if (sets_list.isEmpty() || sets_list.getFirst() != s) {
                if (!s.sets.isEmpty()) {
                    for (Long sit : s.sets) {
                        addSetToList(getSet(sit));
                    }
                }
                sets_list.addLast(s);
                s.number = sets_list.size() - 1;
            }
        }
    }

    public void allocateDummySet() {
        SetGrammar set_c = allocateSet();
        set_c.line = 0;
        set_c.setName(STR_DUMMY);
        Tag t = allocateTag(STR_DUMMY);
        addTagToSet(t, set_c);
        addSet(set_c);
        set_c.number = Integer.MAX_VALUE;
        sets_list.addFirst(set_c);
    }

    public Long removeNumericTags(Long s) {
        SetGrammar set = getSet(s);
        if (!set.sets.isEmpty()) {
            boolean did = false;
            List<Long> sets = set.sets;
            for (long i : sets) {
                long ns = removeNumericTags(i);
                if (ns == 0) {
                    set = getSet(i);
                    System.err.printf("Error: Removing numeric tags for branch resulted in set %S on line %d being empty!\n", set.name, set.line);
                    System.exit(1);
                }
                if (ns != i) {
                    i = ns;
                    did = true;
                }
            }
            if (did) {
                SetGrammar ns = allocateSet();
                ns.type = set.type;
                ns.line = set.line;
                ns.name = STR_GPREFIX;
                ns.name += set.name;
                ns.name = ns.name.concat("_B_");
                ns.sets = sets;
                ns.set_ops = set.set_ops;
                addSet(ns);
                set = ns;
            }
        }
        else {
            boolean did = false;
            Map<List<Tag>, Boolean> ntags = new HashMap<>();
            List<Tag> tags = new ArrayList<>();
		    List<SortedMap <Tag, TrieNodeT>> tries = new ArrayList<>();
            tries.add(set.trie);
            tries.add(set.trie_special);
            for (int i = 0; i < 2; ++i) {
                if (tries.get(i).isEmpty()) {
                    continue;
                }
                Set<List<Tag>> ctags = trie_getTags(tries.get(i));
                for (List<Tag> it : ctags) {
                    boolean special = false;
                    tags.clear();
                    fill_tagvector(it, tags, did, special);
                    if (!tags.isEmpty()) {
                        ntags.put(tags, special);
                    }
                }
            }

            if (!set.ff_tags.empty()) {
                boolean special = false;
                tags.clear();
                fill_tagvector(set.ff_tags.get(), tags, did, special);
                if (!tags.isEmpty()) {
                    ntags.put(tags, special);
                }
            }

            if (did) {
                if (ntags.isEmpty()) {
                    tags.clear();
                    tags.add(single_tags.get(tag_any));
                    ntags.put(tags, true);
                    if (verbosity_level > 0) {
                        System.err.printf("Warning: Set %S was empty and replaced with the * set in the C branch on line %d.\n", set.name, set.line);
                        System.err.flush();
                    }
                }
                SetGrammar ns = allocateSet();
                ns.type = set.type;
                ns.line = set.line;
                ns.name = STR_GPREFIX;
                ns.name += set.name;
                ns.name = ns.name.concat("_B_");

                for (Map.Entry<List<Tag>, Boolean> it : ntags.entrySet()) {
                    if (it.getValue()) {
                        if (it.getKey().size() == 1 && ((it.getKey().getFirst().type & T_FAILFAST)) != 0) {
                            ns.ff_tags.insert(it.getKey().getFirst());
                        }
					else {
                            trie_insert(ns.trie_special, it.getKey());
                        }
                    }
                    else {
                        trie_insert(ns.trie, it.getKey());
                    }
                }
                addSet(ns);
                set = ns;
            }
        }
        return set.hash;
    }

    void getTags(SetGrammar set, Set<List<Tag>> rv) {
        for (Long s : set.sets) {
            getTags(getSet(s), rv);
        }
        List<Tag> tv = new ArrayList<>();
        trie_getTags(set.trie, rv, tv);
        tv.clear();
        trie_getTags(set.trie_special, rv, tv);
    }

    public List<Tag> getTagList_Any(SetGrammar maplist) {
        List<Tag> theTags = new ArrayList<>();
        theTags = getTagList_Any(maplist, theTags);
        return theTags;
    }

    public List<Tag> getTagList_Any(SetGrammar theSet, List<Tag> theTags){
        if ((theSet.type & (ST_SET_UNIFY | ST_TAG_UNIFY)) != 0) {
            theTags.clear();
            theTags.addLast(single_tags.get(tag_any));
        }
        else if (!theSet.sets.isEmpty()) {
            for (long iter : theSet.sets) {
                theTags = getTagList_Any(sets_list.get((int) iter), theTags);
            }
        }
        else {
            trie_getTagList(theSet.trie, theTags);
            trie_getTagList(theSet.trie_special, theTags);
        }
        return theTags;
    }

    public Rule allocateRule() {
        return new Rule();
    }

    void addRule(Rule rule) {
        rule.number = rule_by_number.size();
        rule_by_number.addLast(rule);
    }

    Tag allocateTag(){
        return new Tag();
    }

    Tag allocateTag(String txt) {
        if (txt.charAt(0) == 0) {
            System.err.printf("Error: Empty tag on line %d! Forgot to fill in a ()?\n", lines);
            System.exit(1);
        }
        if (txt.charAt(0) == '(') {
            System.err.printf("Error: Tag '%S' cannot start with ( on line %d! Possible extra opening ( or missing closing ) to the left. If you really meant it, escape it as \\(.\n", txt, lines);
            System.exit(1);
        }

        long thash = hash_value(txt);
        for(Map.Entry<Long, Tag> it: single_tags.entrySet()){
            if(it.getKey() == thash && !it.getValue().empty() && it.getValue().tag.toString().equals(txt)){
                return it.getValue();
            }
        }

        Tag tag = new Tag();
        tag.parseTagRaw(txt.toCharArray(), this);
        return addTag(tag);
    }

    private Tag addTag(Tag tag) {
        long hash = tag.rehash();
        for (int seed = 0; seed < 10000; ++seed) {
            long ih = hash + seed;
            if (single_tags.containsKey(ih)) {
                Tag t = single_tags.get(ih);
                if (t == tag) {
                    return tag;
                }
                if (t.tag == tag.tag) {
                    hash += seed;
                    break;
                }
            }
            else {
                if (verbosity_level > 0 && seed != 0) {
                    System.err.printf("Warning: Tag %S got hash seed %d.\n", tag.tag, seed);
                    System.err.flush();
                }
                tag.seed = seed;
                hash = tag.rehash();
                single_tags_list.addLast(tag);
                tag.number = single_tags_list.size() - 1;
                single_tags.put(hash, tag);
                break;
            }
        }
        return single_tags.get(hash);
    }

    public void addTagToSet(Tag rtag, SetGrammar set) {

        if ((rtag.type & T_ANY) != 0) {
            set.type |= ST_ANY;
        }
        if ((rtag.type & T_FAILFAST) != 0) {
            set.ff_tags.insert(rtag);
        }
        if ((rtag.type & T_SPECIAL) != 0) {
            set.type |= ST_SPECIAL;
            set.trie_special.get(rtag).terminal = true;
        }
        else {
            set.trie.get(rtag).terminal = true;
        }
    }

    public ContextualTest allocateContextualTest() {
        return new ContextualTest();
    }

    public ContextualTest addContextualTest(ContextualTest t) {
        if (t == null) {
            return null;
        }
        t.rehash();

        t.linked = addContextualTest(t.linked);
        for (ContextualTest it : t.ors) {
            addContextualTest(it);
        }

        for (long seed = 0; seed < 1000; ++seed) {
            ContextualTest cit = contexts.get(t.hash + seed);
            if (cit == null) {
                contexts.put(t.hash + seed, t);
                t.hash += seed;
                t.seed = seed;
                if (verbosity_level > 1 && seed != 0) {
                    System.err.printf("Warning: Context on line %d got hash seed %d.\n", t.line, seed);
                    System.err.flush();
                }
                break;
            }
            if (t == cit) {
                break;
            }
        }
        return t;
    }

    void addTemplate(ContextualTest test, String name) {
        long cn = hash_value(name);
        if (templates.containsKey(cn)) {
            System.err.printf("Error: Redefinition attempt for template '%S' on line %d!\n", name, lines);
            System.exit(1);
        }
        templates.put(cn, test);
    }

    public void addAnchor(String to, int at, boolean primary) {
        long ah = allocateTag(to).hash;
        boolean it = anchors.containsKey(ah);
        if (primary && !it) {
            System.err.printf("Error: Redefinition attempt for anchor '%S' on line %d!\n", to, lines);
            System.exit(1);
        }
        if (at > rule_by_number.size()) {
            System.err.printf("Warning: No corresponding rule available for anchor '%S' on line %d!\n", to, lines);
            at = rule_by_number.size();
        }
        if (!it) {
            anchors.put(ah,at);
        }
    }

    public void reindex() {
        reindex(false, false);
    }

    public void reindex(boolean unused_sets, boolean used_tags) {
        for (Map.Entry<Long, SetGrammar> dset : sets_by_contents.entrySet()) {
            if (dset.getValue().number == Integer.MAX_VALUE) {
                dset.getValue().type |= ST_USED;
                continue;
            }
            if (!(dset.getValue().type == ST_STATIC)) {
                dset.getValue().type &= ~ST_USED;
            }
            dset.getValue().number = 0;
        }

        for (String sset : static_sets) {
            Long sh = hash_value(sset);
            if (set_alias.containsValue(sh)) {
                System.err.printf("Error: Static set %S is an alias; only real sets may be made static!\n", sset);
                System.exit(1);
            }
            SetGrammar s = getSet(sh);
            if (s == null) {
                if (verbosity_level > 0) {
                    System.err.printf("Warning: Set %S was not defined, so cannot make it static.\n", sset);
                }
                continue;
            }
            if (!Objects.equals(s.name, sset)) {
                s.setName(sset);
            }
            s.markUsed(this);
            s.type |= ST_STATIC;
        }

        set_alias.clear();
        sets_by_name.clear();
        rules.clear();
        before_sections.clear();
        after_sections.clear();
        null_section.clear();
        sections.clear();
        if (!is_binary) {
            sets_list.getFirst().number = 0;
        }
        set_name_seeds.clear();
        sets_any = null;
        rules_any = null;

        for (Tag iter : single_tags_list) {
            if (iter.regexp != null && is_not_textual(iter.tag.toString())) {
                regex_tags.add(iter.regexp);
            }
            if ((iter.type == T_CASE_INSENSITIVE) && is_not_textual(iter.tag.toString())) {
                icase_tags.insert(iter);
            }
            if (is_binary) {
                continue;
            }
            if (iter.vs_sets == null) {
                continue;
            }
            for (SetGrammar sit : iter.vs_sets) {
                sit.markUsed(this);
            }
        }

        for (Tag titer : single_tags_list) {
            // 1. Verificación de máscara de bits (Bitwise AND)
            /* La expresión (titer.type & T_TEXTUAL) != 0 verifica si el flag T_TEXTUAL está activo (encendido) dentro de la variable type, sin importar si hay otros flags activos al mismo tiempo.
            En cambio, titer.type == T_TEXTUAL exige que type sea exactamente igual a T_TEXTUAL, lo que significa que ningún otro flag puede estar activo.*/
            if ((titer.type & T_TEXTUAL) != 0) {
                continue;
            }

            // 2. Bloque de Expresiones Regulares
            // En Java, 'regex_tags' debe ser una colección de objetos 'java.util.regex.Pattern'
            for (Pattern pattern : regex_tags) {
                // Vincula el texto del tag actual al patrón de la expresión regular
                Matcher matcher = pattern.matcher(titer.tag);
                // uregex_find equivale a matcher.find()
                if (matcher.find()) {
                    titer.type |= T_TEXTUAL; // Operación Bitwise OR para encender el flag
                    break; // Opcional: si ya se activó el flag, puedes romper el bucle interno
                }
            }

            // 3. Bloque de comparación Case-Insensitive
            // En Java, 'icase_tags' contiene objetos con su propiedad 'tag' (String)
            for (Tag iter : icase_tags.get()) {
                // ux_strCaseCompare equivale a equalsIgnoreCase en Java
                // Nota: Si en C++ 'ux_strCaseCompare' devuelve verdadero cuando son IGUALES:
                if (titer.tag.toString().equalsIgnoreCase(iter.tag.toString())) {
                    titer.type |= T_TEXTUAL;
                    break; // Opcional
                }
            }
        }

        for (Map.Entry<Long, Long> it : parentheses.entrySet()) {
            single_tags.get(it.getKey()).markUsed();
            single_tags.get(it.getValue()).markUsed();
        }

        for (long it : preferred_targets) {
            single_tags.get(it).markUsed();
        }

        for (Rule rule : rule_by_number) {
            if (rule.wordform != null) {
                wf_rules.addLast(rule);
            }
            if (rule.type == K_PROTECT) {
                has_protect = true;
            }
            if (is_binary) {
                continue;
            }
            SetGrammar s;
            s = getSet(rule.target);
            s.markUsed(this);
            if (rule.childset1 != 0) {
                s = getSet(rule.childset1);
                s.markUsed(this);
            }
            if (rule.childset2 != 0) {
                s = getSet(rule.childset2);
                s.markUsed(this);
            }
            if (rule.maplist != null) {
                rule.maplist.markUsed(this);
            }
            if (rule.sublist != null) {
                rule.sublist.markUsed(this);
            }
            if (rule.dep_target != null) {
                rule.dep_target.markUsed(this);
            }
            for (ContextualTest it : rule.tests) {
                it.markUsed(this);
            }
            for (ContextualTest it : rule.dep_tests) {
                it.markUsed(this);
            }
        }

        if (!is_binary) {
            if (delimiters != null) {
                delimiters.markUsed(this);
            }
            if (soft_delimiters != null) {
                soft_delimiters.markUsed(this);
            }
            if (text_delimiters != null) {
                text_delimiters.markUsed(this);
            }

            Map<Long, ContextualTest> tosave = new HashMap<>();
            for (Map.Entry<Long, ContextualTest> cntx : templates.entrySet()) {
                if (cntx.getValue().is_used) {
                    tosave.put(cntx.getKey(), cntx.getValue());
                }
            }
            templates = tosave;
            tosave.clear();
            for (Map.Entry<Long, ContextualTest> cntx : contexts.entrySet()) {
                if (cntx.getValue().is_used) {
                    tosave.put(cntx.getKey(), cntx.getValue());
                }
            }
            contexts = tosave;
        }

        if (unused_sets) {
            System.out.print("Unused sets:\n");
            for (Map.Entry<Long, SetGrammar> rset : sets_by_contents.entrySet()) {
                SetGrammar second = rset.getValue();
                if ((second.type & ST_USED) == 0 && !second.name.isEmpty() && !maybe_used_sets.contains(second)) {
                    if (is_not_internal(second.name)) {
                        System.out.printf("Line %d set %S\n", second.line, second.name);
                    }
                }
            }
            System.out.print("End of unused sets.\n");
            System.out.flush();
        }

        // Stuff below this line is not optional...

        for (Map.Entry<Long, SetGrammar> tset : sets_by_contents.entrySet()) {
            SetGrammar second = tset.getValue();
            if ((second.type & ST_USED) != 0) {
                addSetToList(second);
            }
        }

        for (Map.Entry<Long, Tag> iter_tags : single_tags.entrySet()) {
            Tag tag = iter_tags.getValue();
            if (tag.tag.charAt(0) == mapping_prefix) {
                tag.type |= T_MAPPING;
            } else {
                tag.type &= ~T_MAPPING;
            }
        }

        if (!is_binary) {
            for (SetGrammar set : sets_list) {
                set.reindex(this);
            }
            for (SetGrammar set : sets_list) {
                setAdjustSets(set);
            }
        }
        for (SetGrammar set : sets_list) {
            indexSets(set.number, set);
        }

        SortedVector<Integer> sects = new SortedVector<>();

        for (Rule rule : rule_by_number) {
            if (rule.section == -1) {
                before_sections.addLast(rule);
            } else if (rule.section == -2) {
                after_sections.addLast(rule);
            } else if (rule.section == -3) {
                null_section.addLast(rule);
            } else {
                sects.insert(rule.section);
                rules.addLast(rule);
            }
            if (rule.target != 0) {
                SetGrammar set;
                if (is_binary) {
                    set = sets_list.get((int) rule.target);
                } else {
                    set = sets_by_contents.get(rule.target);
                    rule.target = set.number;
                }
                indexSetToRule(rule.number, set);
                rules_by_set.get(rule.target).add(rule.number);
            } else {
                System.err.printf("Warning: Rule on line %d had no target.\n", rule.line);
                System.err.flush();
            }
            if ((rule.maplist != null && (rule.maplist.type & ST_CHILD_UNIFY) != 0) ||
                    (rule.sublist != null && ((rule.sublist.type & ST_CHILD_UNIFY)) != 0)) {
                rule.flags |= RF_CAPTURE_UNIF;
            }
            if (is_binary) {
                continue;
            }
            if (rule.childset1 != 0) {
                SetGrammar set = sets_by_contents.get(rule.childset1);
                rule.childset1 = set.number;
            }
            if (rule.childset2 != 0) {
                SetGrammar set = sets_by_contents.get(rule.childset2);
                rule.childset2 = set.number;
            }
            if (rule.dep_target != null) {
                contextAdjustTarget(rule.dep_target);
            }
            for (ContextualTest test : rule.tests) {
                contextAdjustTarget(test);
            }
            for (ContextualTest test : rule.dep_tests) {
                contextAdjustTarget(test);
            }
        }

        if (!sects.empty()) {
            for (int i = 0; i <= sects.back(); ++i) {
                sections.addLast(i);
            }
        }

        if (sets_by_tag.get(tag_any) != null) {
            sets_any = sets_by_tag.get(tag_any);
        }
        if (rules_by_tag.get(tag_any) != null) {
            rules_any = rules_by_tag.get(tag_any);
        }

        sets_by_contents.clear();

        for (SetGrammar to : sets_list) {
            if ((to.type & ST_STATIC) != 0) {
                long nhash = hash_value(to.name);
                Long cnum = to.number;

                if (sets_by_name.get(nhash) == -1) {
                    sets_by_name.put(nhash, cnum);
                } else if (cnum != sets_list.get(sets_by_name.get(nhash).intValue()).number) {
                    SetGrammar a = sets_list.get(sets_by_name.get(nhash).intValue());
                    if (Objects.equals(a.name, to.name)) {
                        System.err.printf("Error: Static set %S already defined. Redefinition attempted!\n", a.name);
                        System.exit(1);
                    } else {
                        for (int seed = 0; seed < 1000; ++seed) {
                            if (sets_by_name.get(nhash + seed) == -1) {
                                if (verbosity_level > 0) {
                                    System.err.printf("Warning: Static set %S got hash seed %d.\n", to.name, seed);
                                    System.err.flush();
                                }
                                set_name_seeds.put(to.name, seed);
                                sets_by_name.put(nhash + seed, cnum);
                                break;
                            }
                        }
                    }
                }
            }
        }

        // Gather knowledge of which sets have varstrings
        // C++ boost::dynamic_bitset<> sets_vstr(sets_list.size());
        /*
        C++ (boost::dynamic_bitset)	    Java (java.util.BitSet)	    Notas
        boost::dynamic_bitset<>         b(size)	new BitSet(size)	Ambos crecen dinámicamente si se accede a un índice mayor al inicial, y inicializan todos los bits en false.
        .test(index)	                .get(index)	                Devuelve un boolean indicando si el bit está activo.
        .set(index)	                    .set(index)	                Activa el bit en la posición indicada (true).
        */
        BitSet sets_vstr = new BitSet(sets_list.size());
        boolean did = true;
        while (did) {
            did = false;
            for (SetGrammar set : sets_list) {
                if (sets_vstr.get((int) set.number)) {
                    continue;
                }
                for (long iset : set.sets) {
                    if (sets_vstr.get((int) iset)) {
                        sets_vstr.set((int) set.number);
                        did = true;
                        break;
                    }
                }
                if (trie_hasType(set.trie, T_VARSTRING) || trie_hasType(set.trie_special, T_VARSTRING)) {
                    sets_vstr.set((int) set.number);
                    did = true;
                }
            }
        }

        // Gather knowledge of which contexts use unification or varstrings
        Set<ContextualTest> nk = new HashSet<>();
        did = true;
        while (did) {
            did = false;

            for (Map.Entry<Long, ContextualTest> cntx : contexts.entrySet()){
                ContextualTest t = cntx.getValue();
                if (nk.contains(t)) {
                    continue;
                }

                if (t.tmpl != null && nk.contains(t.tmpl)) {
                    did |= nk.add(t);
                    continue;
                }
                if (t.linked != null && nk.contains(t.linked)) {
                    did |= nk.add(t);
                    continue;
                }
                if (t.target != 0 && (sets_list.get((int) t.target).type & MASK_ST_UNIFY) != 0){
                    did |= nk.add(t);
                    continue;
                }
                if (t.target != 0 && sets_vstr.get((int) t.target)) {
                    did |= nk.add(t);
                    continue;
                }
                if (t.barrier != 0 && (sets_list.get((int) t.barrier).type & MASK_ST_UNIFY) != 0){
                    did |= nk.add(t);
                    continue;
                }
                if (t.barrier != 0 && sets_vstr.get((int) t.barrier)) {
                    did |= nk.add(t);
                    continue;
                }
                if (t.cbarrier != 0 && ((sets_list.get((int) t.cbarrier).type & MASK_ST_UNIFY) != 0)){
                    did |= nk.add(t);
                    continue;
                }
                if (t.cbarrier != 0 && sets_vstr.get((int) t.cbarrier)) {
                    did |= nk.add(t);
                }
            }
        }

        for (Rule r : rule_by_number) {
            // Determine whether this rule probably needs KEEPORDER
            if ((r.flags & RF_KEEPORDER) != 0) {
                continue;
            }
            /* While this is a good indication that the unified set is used in the target, it is not 100%
             */
            if (r.target != 0 && (sets_list.get((int) r.target).type & MASK_ST_UNIFY) != 0){
                continue;
            }
            //
            boolean needs = r.sublist != null && sets_vstr.get((int) r.sublist.number);
            if (r.maplist != null && sets_vstr.get((int) r.maplist.number)) {
                needs = true;
            }
            if (r.dep_target != null && nk.contains(r.dep_target)) {
                needs = true;
            }
            for (ContextualTest cntx : r.tests) {
                if (nk.contains(cntx)) {
                    needs = true;
                    break;
                }
            }
            for (ContextualTest cntx : r.dep_tests) {
                if (nk.contains(cntx)) {
                    needs = true;
                    break;
                }
            }
            if (needs) {
                r.flags |= RF_KEEPORDER;
            }
            /* We can do the whole thing fully automatically, so explicit KEEPORDER will eventually be deprecated */
            if (verbosity_level != 0) {
                System.err.printf("Warning: Rule on line %d probably needs KEEPORDER.\n", r.line);
                System.err.flush();
            }
        }

        if (used_tags) {
            for (Map.Entry<Long, Tag> iter_tags : single_tags.entrySet()) {
                Tag tag = iter_tags.getValue();
                if ((tag.type & T_USED) != 0) {
                    String tmp = tag.toString();
                    System.out.printf("%S\n", tmp);
                }
            }
            System.exit(0);
        }
    }

    private void trie_indexToRule(SortedMap<Tag, TrieNodeT> trie, Grammar grammar, int r) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            grammar.indexTagToRule(kv.getKey().hash, r);
            if (kv.getValue().trie != null) {
                trie_indexToRule(kv.getValue().trie, grammar, r);
            }
        }
    }

    private void indexSetToRule(int r, SetGrammar s) {
        if (s.type != 0 & ((ST_SPECIAL | ST_TAG_UNIFY)) != 0) {
            indexTagToRule(tag_any, r);
        }

        trie_indexToRule(s.trie, this, r);
        trie_indexToRule(s.trie_special, this, r);

        for (long i : s.sets) {
            SetGrammar set = sets_list.get((int) i);
            indexSetToRule(r, set);
        }
    }

    private void indexTagToRule(long tagAny, int r) {
        rules_by_tag.get(tagAny).add(r);
    }

    private void trie_indexToSet(SortedMap<Tag, TrieNodeT> trie, Grammar grammar, long r) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            grammar.indexTagToSet(kv.getKey().hash, r);
            if (kv.getValue().trie != null) {
                trie_indexToSet(kv.getValue().trie, grammar, r);
            }
        }
    }

    private void indexSets(long r, SetGrammar s) {
        if ((s.type & (ST_SPECIAL | ST_TAG_UNIFY)) != 0) {
            indexTagToSet(tag_any, r);
            return;
        }

        trie_indexToSet(s.trie, this, r);
        trie_indexToSet(s.trie_special, this, r);

        for (long i : s.sets) {
            SetGrammar set = sets_list.get((int) i);
            indexSets(r, set);
        }
    }

    private void indexTagToSet(long tagAny, long r) {
        /* En este caso concreto, el resize en C++ se usa únicamente para inicializar el tamaño del nuevo dynamic_bitset al insertarlo en el mapa.
        En Java, puedes reemplazar to-do el bloque if por computeIfAbsent, pasándole sets_list.size() directamente al constructor de BitSet.
        En este caso concreto, el resize en C++ se usa únicamente para inicializar el tamaño del nuevo dynamic_bitset al insertarlo en el mapa.
        En Java, puedes reemplazar to-do el bloque if por computeIfAbsent, pasándole sets_list.size() directamente al constructor de BitSet.
         */

        sets_by_tag.computeIfAbsent(tagAny, k -> new BitSet(sets_list.size())).set((int) r);
    }

    private void setAdjustSets(SetGrammar s) {
        if ((s.type & ST_USED) == 0) {
            return;
        }
        s.type &= ~ST_USED;

        for (Long i : s.sets) {
            SetGrammar set = sets_by_contents.get(i);
            setAdjustSets(set);
        }
    }

    private void contextAdjustTarget(ContextualTest test) {
        if (!test.is_used) {
            return;
        }
        test.is_used = false;

        if (test.target != 0) {
            SetGrammar set = sets_by_contents.get(test.target);
            test.target = set.number;
        }
        if (test.barrier != 0) {
            SetGrammar set = sets_by_contents.get(test.barrier);
            test.barrier = set.number;
        }
        if (test.cbarrier != 0) {
            SetGrammar set = sets_by_contents.get(test.cbarrier);
            test.cbarrier = set.number;
        }

        for (ContextualTest tor : test.ors) {
            contextAdjustTarget(tor);
        }
        if (test.tmpl != null) {
            contextAdjustTarget(test.tmpl);
        }
        if (test.linked != null) {
            contextAdjustTarget(test.linked);
        }
    }



    static void trie_unserialize(SortedMap<Tag, TrieNodeT> trie, InputStream input, Grammar grammar, int num_tags) throws IOException {
        DataInputStream d_input = new DataInputStream(input);
        for (int i = 0; i < num_tags; ++i) {
            int u32tmp = d_input.readInt();
            TrieNodeT node = trie.get(grammar.single_tags_list.get(u32tmp));

            int u8tmp = d_input.readUnsignedByte();
            node.terminal = (u8tmp != 0);

            u32tmp = d_input.readInt();
            if (u32tmp != 0) {
                if (!node.trie.isEmpty()) {
                    node.trie = new TreeMap<>(Comparator.comparingLong(tag -> tag.hash));
                }
                trie_unserialize(node.trie, input, grammar, u32tmp);
            }
        }
    }
}
