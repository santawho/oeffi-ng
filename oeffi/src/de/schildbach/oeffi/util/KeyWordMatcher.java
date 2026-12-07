/*
 * Copyright the original author or authors.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package de.schildbach.oeffi.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KeyWordMatcher {
    private static final Pattern queryNoWordChars = Pattern.compile("[^-a-z0-9=.]+");
    private static final Pattern keywordNoWordChars = Pattern.compile("[^-a-z0-9=]+");
    private static final Pattern wordNoiseChars = Pattern.compile("[-'/()]+");
    private static final Logger log = LoggerFactory.getLogger(KeyWordMatcher.class);

    public static class SearchableItem {
        private SearchableItem() {}

        private final List<String> keyWords = new ArrayList<>();

        public void addIndexableText(final String text) {
            addKeyWordsFromText(text, keyWords);
        }

        public void addIndexableString(final String string) {
            addStringAsKeyword(string, keyWords);
        }
    }

    public static class Query {
        public enum Type {
            AND, OR, COMPLEX
        }

        public Match matchTo(final SearchableItem item) {
            return match(item, this);
        }

        private final Type type; // false uses "AND" matching

        private Query(final String query, final Type type) {
            this.type = type;
            this.queryPatterns = new ArrayList<>();
            if (query != null && !query.isEmpty()) {
                final String[] words = queryNoWordChars.split(cleanText(query));
                for (String patternWord : words) {
                    if (patternWord.isEmpty())
                        continue;
                    if (patternWord.startsWith("."))
                        patternWord = "^" + patternWord.substring(1);
                    if (patternWord.endsWith("."))
                        patternWord = patternWord.substring(0, patternWord.length() - 1) + "$";
                    final Pattern pattern = Pattern.compile(patternWord);
                    queryPatterns.add(pattern);
                }
            }
        }

        private final List<Pattern> queryPatterns;
    }

    public static class Match {
        public static final Match FULL = new Match(true, 1);
        public static final Match NONE = new Match(false, 0);

        public final boolean matches;
        public final int score;

        private Match(final boolean matches, final int score) {
            this.matches = matches;
            this.score = score;
        }
    }

    public static SearchableItem createSearchableItem() {
        return new SearchableItem();
    }

    public static Query createAndQuery(final String filter) {
        return new Query(filter, Query.Type.AND);
    }

    public static Query createOrQuery(final String filter) {
        return new Query(filter, Query.Type.OR);
    }

    public static Query createComplexQuery(final String filter) {
        return new Query(filter, Query.Type.COMPLEX);
    }

    private static void addKeyWordsFromText(final String text, final List<String> keyWords) {
        if (text == null || text.isEmpty())
            return;
        final String[] words = keywordNoWordChars.split(cleanText(text));
        for (final String word : words) {
            if (!word.isEmpty())
                keyWords.add(word);
        }
    }

    private static void addStringAsKeyword(final String string, final List<String> keyWords) {
        if (string == null || string.isEmpty())
            return;
        keyWords.add(cleanText(string.replace(' ', '-')));
    }

    private static String cleanText(final String text) {
        if (text == null)
            return null;
        return wordNoiseChars.matcher(toLowerCaseAscii(text)).replaceAll("");
    }

    private static String toLowerCaseAscii(final String text) {
        return text
                .toLowerCase()
                .replace("ä", "ae")
                .replace("ö", "oe")
                .replace("ü", "ue")
                .replace("ß", "ss");
    }

    private static Match matchAnd(final SearchableItem item, final List<Pattern> queryPatterns) {
        boolean matches;
        int score = 0;
        matches = true;
        for (final Pattern queryPattern : queryPatterns) {
            boolean queryMatches = false;
            for (final String itemKeyWord : item.keyWords) {
                final Matcher matcher = queryPattern.matcher(itemKeyWord);
                if (matcher.find()) {
                    final int matchLength = matcher.end() - matcher.start();
                    final int itemKeyWordLength = itemKeyWord.length();
                    queryMatches = true;
                    score += matchLength;
                    if (matchLength == itemKeyWordLength)
                        score += 10;
                }
            }
            matches &= queryMatches;
        }
        return new Match(matches, score);
    }

    private static Match matchOr(final SearchableItem item, final List<Pattern> queryPatterns) {
        boolean matches;
        int score = 0;
        matches = false;
        for (final String itemKeyWord : item.keyWords) {
            final int itemKeyWordLength = itemKeyWord.length();
            boolean itemMatches = false;
            for (final Pattern queryPattern : queryPatterns) {
                final Matcher matcher = queryPattern.matcher(itemKeyWord);
                if (matcher.find()) {
                    final int matchLength = matcher.end() - matcher.start();
                    itemMatches = true;
                    score += matchLength;
                    if (matchLength == itemKeyWordLength)
                        score += 10;
                }
            }
            matches |= itemMatches;
        }
        return new Match(matches, score);
    }

    private static Match matchComplex(final SearchableItem item, final List<Pattern> queryPatterns) {
        return Match.NONE;
    }

    private static Match match(final SearchableItem item, final Query query) {
        final List<Pattern> queryPatterns = query.queryPatterns;
        if (queryPatterns.isEmpty())
            return Match.FULL;

        switch (query.type) {
            case AND:
                return matchAnd(item, queryPatterns);
            case OR:
                return matchOr(item, queryPatterns);
            case COMPLEX:
                return matchComplex(item, queryPatterns);
            default:
                return Match.NONE;
        }
    }
}
