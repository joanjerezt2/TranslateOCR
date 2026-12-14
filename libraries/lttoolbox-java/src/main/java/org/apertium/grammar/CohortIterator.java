package org.apertium.grammar;

import java.util.Set;

public class CohortIterator {

    public CohortIterator(){
        Cohort cohort = null;
        ContextualTest test = null;
        boolean span = false;
    }

    protected boolean m_span = false;
    protected Cohort m_cohort = null;
	protected ContextualTest m_test = null;

    static class TopologyLeftIter{
        Cohort cohort = null;
        ContextualTest test = null;
        boolean span = false;
    }

    static class TopologyRightIter{
        Cohort cohort = null;
        ContextualTest test = null;
        boolean span = false;
    }

    static class DepParentIter{
        Cohort cohort = null;
        ContextualTest test = null;
        boolean span = false;

        protected Set<Cohort> m_seen;
    }

    static class DepDescendentIter{
        Cohort cohort = null;
        ContextualTest test = null;
        boolean span = false;

        Set<Cohort> m_descendents;
        Set<Cohort> m_ai;

    }

    static class DepAncestorIter{
        Cohort cohort = null;
        ContextualTest test = null;
        boolean span = false;

        Set<Cohort> m_ancestors;
        Set<Cohort> m_ai;
    }

}
