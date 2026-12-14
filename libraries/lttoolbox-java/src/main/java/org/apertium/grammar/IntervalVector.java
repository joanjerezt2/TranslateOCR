package org.apertium.grammar;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

public class IntervalVector implements Iterable<Long> {

    private static class Interval {
        long lb;
        long ub;

        Interval(long lb) {
            this.lb = lb;
            this.ub = lb;
        }

        Interval(long lb, long ub) {
            this.lb = lb;
            this.ub = ub;
        }
    }

    private final List<Interval> elements = new ArrayList<>();
    private long size = 0;

    public IntervalVector() {
    }

    public IntervalVector(Iterable<Long> items) {
        for (long item : items) {
            insert(item);
        }
    }

    // Equivalente a std::lower_bound(elements.begin(), elements.end(), t)
    // Busca el primer intervalo donde interval.ub >= t
    private int lowerBoundIndex(long t) {
        int low = 0;
        int high = elements.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (elements.get(mid).ub < t) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    public boolean insert(long t) {
        if (elements.isEmpty()) {
            elements.add(new Interval(t));
            size++;
            return true;
        }

        int idx = lowerBoundIndex(t);
        if (idx < elements.size()) {
            Interval curr = elements.get(idx);
            if (t >= curr.lb && t <= curr.ub) {
                return false; // Ya existe
            }
        }

        if (idx == 0) {
            Interval first = elements.getFirst();
            if (first.ub + 1 == t) {
                first.ub++;
            } else if (first.lb - 1 == t) {
                first.lb--;
            } else {
                elements.addFirst(new Interval(t));
            }
            size++;
            return true;
        }

        Interval prev = elements.get(idx - 1);
        Interval curr = (idx < elements.size()) ? elements.get(idx) : null;

        if (prev.ub + 1 == t) {
            prev.ub++;
            if (curr != null && prev.ub + 1 == curr.lb) {
                prev.ub = curr.ub;
                elements.remove(idx);
            }
        } else if (curr != null && curr.lb == t + 1) {
            curr.lb--;
            if (prev.ub + 1 == curr.lb) {
                prev.ub = curr.ub;
                elements.remove(idx);
            }
        } else {
            elements.add(idx, new Interval(t));
        }

        size++;
        return true;
    }

    public boolean pushBack(long t) {
        return insert(t);
    }

    public boolean erase(long t) {
        int idx = lowerBoundIndex(t);
        if (idx == elements.size()) {
            return false;
        }
        Interval curr = elements.get(idx);
        if (curr.ub < t || curr.lb > t) {
            return false;
        }

        if (curr.lb == t && curr.ub == t) {
            elements.remove(idx);
        } else if (curr.ub == t) {
            curr.ub--;
        } else if (curr.lb == t) {
            curr.lb++;
        } else {
            // Divide el intervalo en dos
            elements.add(idx + 1, new Interval(t + 1, curr.ub));
            curr.ub = t - 1;
        }

        size--;
        return true;
    }

    public boolean contains(long t) {
        int idx = lowerBoundIndex(t);
        if (idx == elements.size()) {
            return false;
        }
        Interval curr = elements.get(idx);
        return t >= curr.lb && t <= curr.ub;
    }

    // Equivalente a lower_bound(t) devolviendo el valor encontrado (o -1 si es end())
    public long lowerBound(long t) {
        int idx = lowerBoundIndex(t);
        if (idx == elements.size()) {
            return -1;
        }
        Interval curr = elements.get(idx);
        if (curr.ub < t) {
            idx++;
            if (idx == elements.size()) {
                return -1;
            }
            return elements.get(idx).lb;
        }
        return Math.max(curr.lb, t);
    }

    public long front() {
        return elements.getFirst().lb;
    }

    public long back() {
        return elements.getLast().ub;
    }

    public long size() {
        return size;
    }

    public boolean empty() {
        return elements.isEmpty();
    }

    public void clear() {
        elements.clear();
        size = 0;
    }

    public IntervalVector intersect(IntervalVector other) {
        IntervalVector rv = new IntervalVector();
        if (this.empty() || other.empty()) {
            return rv;
        }

        int i = 0;
        int j = 0;
        while (i < this.elements.size() && j < other.elements.size()) {
            Interval a = this.elements.get(i);
            Interval b = other.elements.get(j);

            if (a.ub < b.lb) {
                i++;
            } else if (b.ub < a.lb) {
                j++;
            } else {
                long lb = Math.max(a.lb, b.lb);
                long ub = Math.min(a.ub, b.ub);

                if (!rv.elements.isEmpty() && rv.elements.getLast().ub + 1 == lb) {
                    rv.elements.getLast().ub = ub;
                } else {
                    rv.elements.add(new Interval(lb, ub));
                }
                rv.size += (ub - lb + 1);

                if (a.ub < b.ub) {
                    i++;
                } else {
                    j++;
                }
            }
        }
        return rv;
    }

    @Override
    public Iterator<Long> iterator() {
        return new Iterator<>() {
            private int idx = 0;
            private long current = elements.isEmpty() ? 0 : elements.getFirst().lb;

            @Override
            public boolean hasNext() {
                return idx < elements.size();
            }

            @Override
            public Long next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                long val = current;
                Interval currInterval = elements.get(idx);
                if (current == currInterval.ub) {
                    idx++;
                    if (idx < elements.size()) {
                        current = elements.get(idx).lb;
                    }
                } else {
                    current++;
                }
                return val;
            }
        };
    }
}

