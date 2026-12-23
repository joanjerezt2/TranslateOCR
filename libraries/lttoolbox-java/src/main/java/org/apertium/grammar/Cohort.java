package org.apertium.grammar;

import java.util.*;

import static org.apache.commons.lang3.StringUtils.EMPTY;
import static org.apertium.grammar.Inlines.NUMERIC_MAX;
import static org.apertium.grammar.Inlines.NUMERIC_MIN;
import static org.apertium.grammar.Reading.free_reading;

/**
 * @author Joan Jerez Torres, ToBeIT
 * @serial GPL 3.0
 * Port to Java language
 */

public class Cohort implements Pool.Recyclable {
    public static final int DEP_NO_PARENT = Integer.MAX_VALUE;
    static Pool<Cohort> pool_cohorts;

    static int CT_ENCLOSED    = 1;
    static int CT_RELATED     = (1 <<  1);
    static int CT_REMOVED     = (1 <<  2);
    static int CT_NUM_CURRENT = (1 <<  3);
    static int CT_DEP_DONE    = (1 <<  4);
    static int CT_AP_UNKNOWN  = (1 <<  5);
    static int CT_IGNORED     = (1 <<  6);

    public int type = 0;
    // ToDo: Get rid of global_number in favour of Cohort* relations
    public long global_number = 0;
    public int local_number = 0;
    public int enclosed = 0;
    public Tag wordform = null;
    public long dep_self = 0;
    public long dep_parent = DEP_NO_PARENT;
    public long is_pleft = 0;
    public long is_pright = 0;
    public SingleWindow parent;
    public String text;
    public String wblank;
    public Cohort prev = null;
    public Cohort next = null;
    public Reading wread = null;
    public List<Reading> readings = new ArrayList<>();
    public List<Reading> deleted = new ArrayList<>();
    public List<Reading> delayed = new ArrayList<>();
    public List<Reading> ignored = new ArrayList<>();
    public Map<Long, Double> num_max = new HashMap<>(), num_min = new HashMap<>();
    public List<Integer> dep_children = new ArrayList<>();
    public BitSet possible_sets;
    public Map<Long, SortedVector<Long>> relations = new HashMap<>();
    public Map<Long, SortedVector<Long>> relations_input = new HashMap<>();
    public int line_number = 0;

    static Cohort alloc_cohort(SingleWindow p) {
        Cohort c = pool_cohorts.get();
        if (c == null) {
            c = new Cohort(p);
        }
        else {
            c.parent = p;
        }
        return c;
    }

    static void free_cohort(Cohort c) {
        if (c == null) {
            return;
        }
        pool_cohorts.put(c);
    }

    public Cohort(SingleWindow p) {
        this.parent = p;
    }

    @Override
    public void clear() {
        if (parent != null && parent.parent != null) {
            parent.parent.cohort_map.remove(global_number);
            parent.parent.dep_window.remove(global_number);
        }
        detach();

        type = 0;
        global_number = 0;
        local_number = 0;
        enclosed = 0;
        wordform = null;
        dep_self = 0;
        dep_parent = DEP_NO_PARENT;
        is_pleft = 0;
        is_pright = 0;
        parent = null;
        line_number = 0;

        text = EMPTY;
        wblank = EMPTY;
        num_max.clear();
        num_min.clear();
        dep_children.clear();
        possible_sets = null;
        relations = new HashMap<>();
        relations_input = new HashMap<>();

        for (Reading iter : readings) {
            free_reading(iter);
        }
        for (Reading iter : deleted) {
            free_reading(iter);
        }
        for (Reading iter : delayed) {
            free_reading(iter);
        }
        for (Reading iter : ignored) {
            free_reading(iter);
        }
        free_reading(wread);

        readings.clear();
        deleted.clear();
        delayed.clear();
        wread = null;
    }

    private void detach() {
        if (prev != null) {
            prev.next = next;
        }
        if (next != null) {
            next.prev = prev;
        }
        prev = next = null;
    }

    public void appendReading(Reading read, List<Reading> readings) {
        readings.addLast(read);
        if (read.number == 0) {
            read.number = readings.size() * 1000 + 1000;
        }
        type &= ~CT_NUM_CURRENT;
    }

    public void appendReading(Reading read) {
        appendReading(read, readings);
    }

    private void updateMinMax() {
        if ((type & CT_NUM_CURRENT) != 0) {
            return;
        }
        num_min.clear();
        num_max.clear();
        for (Reading rter : readings) {
            for (Map.Entry<Integer, Tag> nter : rter.tags_numerical.entrySet()) {
			    Tag tag = nter.getValue();
                if (!num_min.containsKey(tag.comparison_hash) || tag.comparison_val < num_min.get(tag.comparison_hash)) {
                    num_min.put(tag.comparison_hash, tag.comparison_val);
                }
                if (!num_max.containsKey(tag.comparison_hash) || tag.comparison_val > num_max.get(tag.comparison_hash)) {
                    num_max.put(tag.comparison_hash, tag.comparison_val);
                }
            }
        }
        type |= CT_NUM_CURRENT;
    }

    public double getMin(long key) {
        updateMinMax();
        if (num_min.containsKey(key)) {
            return num_min.get(key);
        }
        return NUMERIC_MIN;
    }

    public double getMax(long key) {
        updateMinMax();
        if (num_max.containsKey(key)) {
            return num_max.get(key);
        }
        return NUMERIC_MAX;
    }

    public void setRelated() {
        type |= CT_RELATED;
        for (Reading r : readings) {
            r.noprint = false;
        }
    }

    public void unignoreAll() {
        if (!ignored.isEmpty()) {
            for (Reading r : ignored) {
                r.deleted = false;
                readings.add(r);
            }
            ignored.clear();
        }
    }

    public void addChild(long depSelf) {

    }
}
