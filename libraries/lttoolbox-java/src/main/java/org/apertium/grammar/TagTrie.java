package org.apertium.grammar;

import java.util.*;

import static org.apertium.grammar.Inlines.hash_value;

public class TagTrie {

    public static class TrieNodeT {
        boolean terminal = false;
        SortedMap<Tag, TrieNodeT> trie = new TreeMap<>(Comparator.comparingLong(tag -> tag.hash));
    }

    static void trie_getTags(SortedMap<Tag, TrieNodeT> trie, Set<List<Tag>> rv, List<Tag> tv) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            tv.addLast(kv.getKey());
            if (kv.getValue().terminal) {
                tv.sort(Comparator.comparingLong(a -> a.hash));
                // C++ std::sort(tv.begin(), tv.end(), compare_Tag());
                rv.add(tv);
                tv.removeLast();
                continue;
            }
            if (kv.getValue().trie != null) {
                trie_getTags(kv.getValue().trie, rv, tv);
            }
        }
    }

    static Set<List<Tag>> trie_getTags(SortedMap<Tag, TrieNodeT> trie) {
        Set<List<Tag>> rv = new TreeSet<>(Tag.compareTagVector);
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            List<Tag> tv = new ArrayList<>();
            tv.addLast(kv.getKey());
            if (kv.getValue().terminal) {
                tv.sort(Comparator.comparingLong(a -> a.hash));
                // C++ std::sort(tv.begin(), tv.end(), compare_Tag());
                rv.add(tv);
                tv.removeLast();
                continue;
            }
            if (kv.getValue().trie != null) {
                trie_getTags(kv.getValue().trie, rv, tv);
            }
        }
        return rv;
    }

    static boolean trie_getTagList(SortedMap<Tag, TrieNodeT> trie, List<Tag> theTags, Map.Entry<Tag, TrieNodeT> node) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            theTags.addLast(kv.getKey());
            if (node == kv) {
                return true;
            }
            if (kv.getValue().trie != null && trie_getTagList(kv.getValue().trie, theTags, node)) {
                return true;
            }
            theTags.removeLast();
        }
        return false;
    }

    static void trie_getTagList(SortedMap<Tag, TrieNodeT> trie, List<Tag> theTags) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            theTags.addLast(kv.getKey());
            if (!kv.getValue().trie.isEmpty()) {
                trie_getTagList(kv.getValue().trie, theTags);
            }
        }
    }

    static List<Tag> trie_getTagList(SortedMap<Tag, TrieNodeT> trie) {
        List<Tag> theTags = new ArrayList<>();
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()){
            theTags.add(kv.getKey());
            if (kv.getValue().trie != null) {
                trie_getTagList(kv.getValue().trie, theTags);
            }
        }
        return theTags;
    }

    static void trie_markused(SortedMap<Tag, TrieNodeT> trie) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            kv.getKey().markUsed();
            if (kv.getValue().trie != null) {
                trie_markused(kv.getValue().trie);
            }
        }
    }

    static boolean trie_insert(SortedMap<Tag, TrieNodeT> trieSpecial, List<Tag> tv) {
        return trie_insert(trieSpecial, tv, 0);
    }

    static boolean trie_insert(SortedMap<Tag, TrieNodeT> trieSpecial, List<Tag> tv, int w) {
        TrieNodeT node = trieSpecial.get(tv.get(w));
        if (node.terminal) {
            return false;
        }
        if (w < tv.size() - 1) {
            if (!node.trie.isEmpty()) {
                node.trie = new TreeMap<>(Comparator.comparingLong(tag -> tag.hash));
            }
            return trie_insert(node.trie, tv, w + 1);
        }
        node.terminal = true;
        node.trie.clear();
        return true;
    }

    static void trie_delete(SortedMap<Tag, TrieNodeT> trie) {
        for (Map.Entry<Tag, TrieNodeT> p : trie.entrySet()) {
            if (p.getValue().trie != null) {
                trie_delete(p.getValue().trie);
                p.getValue().trie.clear();
            }
        }
    }

    static long trie_rehash(SortedMap<Tag, TrieNodeT> trie) {
        long retval = 0;
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            retval = hash_value(kv.getKey().hash, retval);
            if (!kv.getValue().trie.isEmpty()) {
                retval = hash_value(trie_rehash(kv.getValue().trie), retval);
            }
        }
        return retval;
    }

    static boolean trie_singular(SortedMap<Tag, TrieNodeT> trie) {
        if (trie.size() != 1) {
            return false;
        }
        TrieNodeT node = trie.entrySet().iterator().next().getValue();
        if (node.terminal) {
            return true;
        }
        if (node.trie.isEmpty()) {
            return trie_singular(node.trie);
        }
        return false;

    }

    public static boolean trie_hasType(SortedMap<Tag, TrieNodeT> trie, int type) {
        for (Map.Entry<Tag, TrieNodeT> kv : trie.entrySet()) {
            if (kv.getKey().type != 0 & type != 0) {
                return true;
            }
            if (kv.getValue().trie != null && trie_hasType(kv.getValue().trie, type)) {
                return true;
            }
        }
        return false;
    }
}
