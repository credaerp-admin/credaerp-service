package com.saitech.pos.dao;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HsnMappingDAOTest {

    @Test
    void shouldAutoReplaceWhenCurrentHsnIsMissing() {
        assertTrue(HsnMappingDAO.shouldAutoReplaceCurrent("", "30049099"));
    }

    @Test
    void shouldAutoReplaceWhenCandidateExtendsCurrentFourDigitChapter() {
        assertTrue(HsnMappingDAO.shouldAutoReplaceCurrent("3004", "30049099"));
        assertTrue(HsnMappingDAO.shouldAutoReplaceCurrent("3004", "300490"));
    }

    @Test
    void shouldNotAutoReplaceWhenCandidateDoesNotMatchCurrentChapter() {
        assertFalse(HsnMappingDAO.shouldAutoReplaceCurrent("3004", "30031090"));
    }

    @Test
    void shouldNotAutoReplaceWhenCurrentHsnIsAlreadySpecific() {
        assertFalse(HsnMappingDAO.shouldAutoReplaceCurrent("300490", "30049099"));
        assertFalse(HsnMappingDAO.shouldAutoReplaceCurrent("30049099", "30049099"));
    }

    @Test
    void shouldNotAutoReplaceWithFourDigitCandidate() {
        assertFalse(HsnMappingDAO.shouldAutoReplaceCurrent("", "3004"));
    }
}
