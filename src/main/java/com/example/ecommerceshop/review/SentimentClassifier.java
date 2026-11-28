package com.example.ecommerceshop.review;

import jakarta.annotation.PostConstruct;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Trains a phrase-aware multinomial Naive Bayes model from UIT-ViSFD and admin-confirmed reviews. */
@Component
public class SentimentClassifier {
    private static final List<String> LABELS = List.of("POSITIVE", "NEUTRAL", "NEGATIVE");
    private static final Set<String> NEGATION_WORDS = Set.of("khong", "chua", "chang", "cha", "dau");
    private static final Set<String> POSITIVE_WORDS = Set.of("tot", "dep", "ben", "on");
    private static final Set<String> NEGATIVE_WORDS = Set.of("kem", "te", "xau", "loi", "hu", "cham");
    private static final Set<String> INTENSIFIERS = Set.of("rat", "qua", "cuc", "vo", "cung");
    private static final int NEUTRAL_SAMPLE_WEIGHT = 4;
    private static final Pattern NON_WORD = Pattern.compile("[^a-z0-9]+", Pattern.CASE_INSENSITIVE);
    private final JdbcTemplate jdbc;
    private volatile Model model = new Model();
    private volatile Benchmark benchmark = new Benchmark(0, 0, 0, 0, List.of());
    private int trainingSize;

    public SentimentClassifier(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @PostConstruct
    synchronized void train() {
        List<Sample> sourceSamples = loadBundledDataset("training.tsv");
        List<Sample> evaluationSamples = loadBundledDataset("evaluation.tsv");
        Model trained = new Model();
        sourceSamples.forEach(sample -> trained.addSample(sample.label(), sample.text(),
                "NEUTRAL".equals(sample.label()) ? NEUTRAL_SAMPLE_WEIGHT : 1));
        validateTrainingData(trained);
        benchmark = evaluateHoldout(trained, sourceSamples.size(), evaluationSamples);
        trainFromAdminCorrections(trained);
        validateTrainingData(trained);
        model = trained;
        trainingSize = trained.trainingSize;
        refreshExistingModelPredictions(trained);
    }

    public synchronized int retrainWithAdminCorrections() {
        train();
        return trainingSize;
    }

    public Benchmark getBenchmark() { return benchmark; }

    private List<Sample> loadBundledDataset(String filename) {
        List<Sample> samples = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("sentiment/" + filename).getInputStream(), StandardCharsets.UTF_8))) {
            reader.lines().forEach(line -> {
                int separator = line.indexOf('\t');
                if (separator <= 0 || separator == line.length() - 1) return;
                String label = line.substring(0, separator).trim().toUpperCase(Locale.ROOT);
                if (LABELS.contains(label)) samples.add(new Sample(label, line.substring(separator + 1)));
            });
        } catch (Exception exception) {
            throw new IllegalStateException("Không thể nạp dataset huấn luyện sentiment.", exception);
        }
        return samples;
    }

    private void trainFromAdminCorrections(Model target) {
        jdbc.query("SELECT comment,sentiment FROM product_reviews WHERE sentiment_source='ADMIN' AND sentiment IS NOT NULL",
                (RowCallbackHandler) rs -> target.addSample(rs.getString("sentiment"), rs.getString("comment")));
    }

    private void refreshExistingModelPredictions(Model trained) {
        List<Object[]> updates = new ArrayList<>();
        jdbc.query("SELECT id,comment FROM product_reviews WHERE sentiment_source='MODEL'",
                (RowCallbackHandler) rs -> {
                    Prediction prediction = trained.predict(rs.getString("comment"));
                    updates.add(new Object[]{prediction.label(), prediction.confidence(),
                            prediction.label(), prediction.confidence(), rs.getLong("id")});
                });
        if (!updates.isEmpty()) {
            jdbc.batchUpdate("""
                    UPDATE product_reviews
                    SET sentiment=?,sentiment_confidence=?,model_sentiment=?,model_confidence=?
                    WHERE id=? AND sentiment_source='MODEL'
                    """, updates);
        }
    }

    private void validateTrainingData(Model trained) {
        if (trained.trainingSize == 0 || LABELS.stream().anyMatch(label -> !trained.documentCounts.containsKey(label))) {
            throw new IllegalStateException("Dataset sentiment phải có dữ liệu cho cả 3 nhãn.");
        }
    }

    private Benchmark evaluateHoldout(Model evaluationModel, int sourceExamples, List<Sample> holdout) {
        int[][] confusion = new int[LABELS.size()][LABELS.size()];
        for (Sample sample : holdout) {
            String predicted = evaluationModel.predict(sample.text()).label();
            confusion[LABELS.indexOf(sample.label())][LABELS.indexOf(predicted)]++;
        }

        int correct = 0;
        double macroF1 = 0;
        List<ClassMetric> classMetrics = new ArrayList<>();
        for (int i = 0; i < LABELS.size(); i++) {
            int truePositive = confusion[i][i];
            int support = 0;
            int predictedCount = 0;
            for (int j = 0; j < LABELS.size(); j++) {
                support += confusion[i][j];
                predictedCount += confusion[j][i];
            }
            correct += truePositive;
            double precision = predictedCount == 0 ? 0 : (double) truePositive / predictedCount;
            double recall = support == 0 ? 0 : (double) truePositive / support;
            double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
            macroF1 += f1;
            classMetrics.add(new ClassMetric(LABELS.get(i), support, precision, recall, f1));
        }
        return new Benchmark(sourceExamples, holdout.size(),
                holdout.isEmpty() ? 0 : (double) correct / holdout.size(), macroF1 / LABELS.size(), classMetrics);
    }

    public Prediction predict(String text) { return model.predict(text); }

    private static List<String> tokenize(String text) {
        List<String> words = normalizedWords(text);
        if (words.isEmpty()) return List.of();

        List<String> features = new ArrayList<>(words);
        for (int i = 0; i < words.size(); i++) {
            if (!NEGATION_WORDS.contains(words.get(i))) continue;
            for (int next = i + 1; next < Math.min(words.size(), i + 4); next++) {
                features.add("negated:" + words.get(next));
                if (next == i + 1) features.add("bigram:" + words.get(i) + "_" + words.get(next));
            }
        }
        return features;
    }

    private static List<String> normalizedWords(String text) {
        String folded = Normalizer.normalize(text == null ? "" : text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        folded = folded.replaceAll("([a-z])\\1{2,}", "$1")
                .replaceAll("\\b(k|ko|kh|khong|hong|hok|hem|k0|khg|kg)\\b", "khong")
                .replaceAll("\\b(dc|duoc)\\b", "duoc")
                .replaceAll("\\b(mik|mk)\\b", "minh")
                .replaceAll("\\b(vs)\\b", "voi")
                .replaceAll("\\b(sp)\\b", "san pham");
        String normalized = NON_WORD.matcher(folded).replaceAll(" ").trim();
        if (normalized.isEmpty()) return List.of();
        List<String> words = new ArrayList<>();
        for (String token : normalized.split("\\s+")) if (token.length() > 1) words.add(token);
        return words;
    }

    /** Corrects unambiguous polarity words that sparse product-review training can misclassify. */
    private static Prediction lexicalOverride(String text) {
        List<String> words = normalizedWords(text);
        int positive = 0;
        int negative = 0;
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            if (!POSITIVE_WORDS.contains(word) && !NEGATIVE_WORDS.contains(word)) continue;

            boolean negated = false;
            for (int previous = Math.max(0, i - 2); previous < i; previous++) {
                if (NEGATION_WORDS.contains(words.get(previous))) {
                    negated = true;
                    break;
                }
            }
            boolean intensified = i > 0 && INTENSIFIERS.contains(words.get(i - 1));
            int weight = intensified ? 2 : 1;
            boolean isPositiveWord = POSITIVE_WORDS.contains(word);
            if (isPositiveWord != negated) positive += weight;
            else negative += weight;
        }

        if (positive == negative || Math.abs(positive - negative) < 1) return null;
        if (positive > 0 && negative > 0 && Math.abs(positive - negative) < 2) return null;
        return positive > negative
                ? new Prediction("POSITIVE", 0.85)
                : new Prediction("NEGATIVE", 0.85);
    }

    private record Sample(String label, String text) {}
    public record Prediction(String label, double confidence) {}
    public record ClassMetric(String label, int support, double precision, double recall, double f1) {}
    public record Benchmark(int sourceExamples, int heldOutExamples, double accuracy, double macroF1,
                            List<ClassMetric> classes) {}

    private static final class Model {
        private final Map<String, Map<String, Integer>> wordCounts = new HashMap<>();
        private final Map<String, Integer> tokenTotals = new HashMap<>();
        private final Map<String, Integer> documentCounts = new HashMap<>();
        private final Set<String> vocabulary = new HashSet<>();
        private int trainingSize;

        private void addSample(String label, String text) {
            addSample(label, text, 1);
        }

        private void addSample(String label, String text, int sampleWeight) {
            List<String> tokens = tokenize(text);
            if (tokens.isEmpty() || !LABELS.contains(label) || sampleWeight < 1) return;
            trainingSize++;
            documentCounts.merge(label, sampleWeight, Integer::sum);
            Map<String, Integer> counts = wordCounts.computeIfAbsent(label, ignored -> new HashMap<>());
            for (String token : tokens) {
                vocabulary.add(token);
                counts.merge(token, sampleWeight, Integer::sum);
                tokenTotals.merge(label, sampleWeight, Integer::sum);
            }
        }

        private Prediction predict(String text) {
            Prediction lexical = lexicalOverride(text);
            if (lexical != null) return lexical;

            List<String> tokens = tokenize(text);
            Map<String, Double> logScores = new HashMap<>();
            int vocabularySize = Math.max(vocabulary.size(), 1);
            for (String label : LABELS) {
                double score = -Math.log(LABELS.size());
                Map<String, Integer> counts = wordCounts.getOrDefault(label, Map.of());
                int total = tokenTotals.getOrDefault(label, 0);
                for (String token : tokens) {
                    score += Math.log((counts.getOrDefault(token, 0) + 1.0) / (total + vocabularySize));
                }
                logScores.put(label, score);
            }
            double max = logScores.values().stream().mapToDouble(Double::doubleValue).max().orElse(0);
            double sum = logScores.values().stream().mapToDouble(score -> Math.exp(score - max)).sum();
            String best = LABELS.stream().max((left, right) -> Double.compare(logScores.get(left), logScores.get(right))).orElse("NEUTRAL");
            double confidence = sum == 0 ? 0 : Math.exp(logScores.get(best) - max) / sum;
            return new Prediction(best, confidence);
        }
    }
}
