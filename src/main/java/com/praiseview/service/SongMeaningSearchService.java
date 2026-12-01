package com.praiseview.service;

import com.praiseview.model.Song;
import com.praiseview.model.Verse;

import java.text.Normalizer;
import java.util.*;
import java.util.stream.Collectors;

/** Offline, category-scoped relevance ranking over the song library. */
public final class SongMeaningSearchService {
    private static final Map<String, Set<String>> RELATED_TERMS = Map.ofEntries(
            Map.entry("grace", Set.of("mercy", "forgiveness", "salvation", "undeserved", "kindness", "redeem")),
            Map.entry("christmas", Set.of("nativity", "bethlehem", "manger", "incarnation", "birth", "christ child")),
            Map.entry("worship", Set.of("praise", "adoration", "glory", "exalt", "honor")),
            Map.entry("hope", Set.of("trust", "faith", "promise", "future", "refuge")),
            Map.entry("comfort", Set.of("peace", "healing", "help", "strength", "refuge", "sorrow")),
            Map.entry("love", Set.of("beloved", "compassion", "charity", "mercy", "devotion")),
            Map.entry("cross", Set.of("calvary", "crucified", "atonement", "sacrifice", "blood")),
            Map.entry("resurrection", Set.of("risen", "alive", "victory", "empty tomb", "conquered")),
            Map.entry("repentance", Set.of("forgive", "confession", "sin", "turn", "cleanse")),
            Map.entry("thanksgiving", Set.of("thanks", "grateful", "gratitude", "blessing"))
    );
    private static final Set<String> STOP_WORDS = Set.of("a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "in", "into", "is", "it", "of", "on", "or", "the", "to", "with", "about", "songs", "song");

    public List<Match> search(Collection<Song> songs, String query) {
        List<String> queryTerms = tokens(query).stream().filter(t -> !STOP_WORDS.contains(t)).distinct().toList();
        if (queryTerms.isEmpty()) return List.of();

        List<Scored> scored = new ArrayList<>();
        for (Song song : songs) {
            String title = normalize(Objects.toString(song.getTitle(), ""));
            String category = normalize(Objects.toString(song.getCategory(), ""));
            String lyrics = song.getVerses() == null ? "" : song.getVerses().stream()
                    .filter(Objects::nonNull).map(Verse::getContent).filter(Objects::nonNull)
                    .map(SongMeaningSearchService::normalize).collect(Collectors.joining(" "));
            double score = 0;
            Evidence bestEvidence = new Evidence(0, "Lyrics contain a related word.");
            for (String term : queryTerms) {
                double termWeight = term.length() < 3 ? 0.5 : 1.0;
                double titleScore = fieldScore(title, term) * 4.0 * termWeight;
                double categoryScore = fieldScore(category, term) * 2.0 * termWeight;
                double lyricsScore = fieldScore(lyrics, term) * termWeight;
                score += titleScore + categoryScore + lyricsScore;
                bestEvidence = better(bestEvidence, new Evidence(titleScore, "Title includes “" + term + "”."));
                bestEvidence = better(bestEvidence, new Evidence(categoryScore, "Category includes “" + term + "”."));
                bestEvidence = better(bestEvidence, new Evidence(lyricsScore, "Lyrics include “" + term + "”."));
                for (String related : RELATED_TERMS.getOrDefault(term, Set.of())) {
                    String normalizedRelated = normalize(related);
                    double relatedTitleScore = fieldScore(title, normalizedRelated) * 2.0 * termWeight;
                    double relatedCategoryScore = fieldScore(category, normalizedRelated) * termWeight;
                    double relatedLyricsScore = fieldScore(lyrics, normalizedRelated) * 0.75 * termWeight;
                    score += relatedTitleScore + relatedCategoryScore + relatedLyricsScore;
                    bestEvidence = better(bestEvidence, new Evidence(relatedTitleScore,
                            "Title includes “" + related + "”, related to “" + term + "”."));
                    bestEvidence = better(bestEvidence, new Evidence(relatedCategoryScore,
                            "Category includes “" + related + "”, related to “" + term + "”."));
                    bestEvidence = better(bestEvidence, new Evidence(relatedLyricsScore,
                            "Lyrics mention “" + related + "”, related to “" + term + "”."));
                }
            }
            if (score > 0) scored.add(new Scored(song, score, bestEvidence.description()));
        }
        double maximum = scored.stream().mapToDouble(Scored::score).max().orElse(1.0);
        return scored.stream().sorted(Comparator.comparingDouble(Scored::score).reversed()
                        .thenComparing(s -> Objects.toString(s.song().getTitle(), ""), String.CASE_INSENSITIVE_ORDER))
                .map(s -> new Match(s.song(), Math.max(1, (int) Math.round(s.score() / maximum * 100)), s.explanation()))
                .toList();
    }

    private static Evidence better(Evidence current, Evidence candidate) {
        return candidate.score() > current.score() ? candidate : current;
    }

    private static double fieldScore(String field, String term) {
        if (term.isBlank() || field.isBlank()) return 0;
        int count = 0;
        int at = -1;
        while ((at = field.indexOf(term, at + 1)) >= 0) count++;
        if (count == 0) return 0;
        // Diminishing returns prevent repeated chorus lines from dominating the results.
        return 1.0 + Math.min(2.0, Math.log(count + 1));
    }

    private static List<String> tokens(String text) {
        return Arrays.stream(normalize(Objects.toString(text, "")).split("\\s+"))
                .filter(t -> !t.isBlank()).toList();
    }

    private static String normalize(String text) {
        return Normalizer.normalize(Objects.toString(text, ""), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N} ]", " ").replaceAll("\\s+", " ").trim();
    }

    private record Evidence(double score, String description) { }
    private record Scored(Song song, double score, String explanation) { }
    public record Match(Song song, int score, String explanation) { }
}
