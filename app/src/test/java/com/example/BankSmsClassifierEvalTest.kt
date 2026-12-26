package com.example

import com.example.ml.BankSmsParser
import com.example.ml.NaiveBayesClassifier
import com.example.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * Held-out evaluation of the classifier on real-format bank SMS that are not part of the seeded
 * training data. The messages live in `app/src/test/resources/sms_eval.csv`.
 *
 * Run it with:
 *   ./gradlew test --tests "com.example.BankSmsClassifierEvalTest" --info
 *
 * The confusion matrix and the per-category precision and recall are printed to stdout. The
 * assertions are floors rather than targets: they fail the build if the classifier gets worse.
 */
class BankSmsClassifierEvalTest {

    private data class Sample(val sms: String, val expected: ExpenseCategory)

    @Test
    fun evaluateOnLabelledCsv_printsConfusionMatrix() {
        val samples = loadSamples()
        assertTrue("The evaluation CSV should hold at least 40 labelled SMS", samples.size >= 40)

        val classifier = NaiveBayesClassifier()
        val predictions = samples.map { it.expected to classifier.classify(it.sms).predictedCategory }

        val categories = ExpenseCategory.entries
        val matrix = categories.associateWith { actual ->
            categories.associateWith { 0 }.toMutableMap()
        }
        var correct = 0
        for ((expected, predicted) in predictions) {
            val row = matrix.getValue(expected)
            row[predicted] = (row[predicted] ?: 0) + 1
            if (expected == predicted) correct++
        }

        val report = StringBuilder()
        report.appendLine()
        report.appendLine("Bank SMS classifier evaluation: ${samples.size} labelled messages, none of them seeded")
        report.appendLine()
        report.appendLine("Confusion matrix (rows = labelled category, columns = prediction)")
        report.append(" ".repeat(24))
        categories.forEach { report.append(String.format(Locale.ROOT, "%5s", it.name.take(3))) }
        report.appendLine()
        categories.forEach { actual ->
            report.append(String.format(Locale.ROOT, "%-23s", actual.displayName))
            categories.forEach { predicted ->
                report.append(String.format(Locale.ROOT, "%5d", matrix.getValue(actual).getValue(predicted)))
            }
            report.appendLine()
        }

        var macroRecall = 0.0
        var worstRecall = 1.0
        report.appendLine()
        report.appendLine("Per-category precision and recall")
        categories.forEach { category ->
            val truePositives = matrix.getValue(category).getValue(category)
            val labelledTotal = matrix.getValue(category).values.sum()
            val predictedTotal = categories.sumOf { matrix.getValue(it).getValue(category) }
            val precision = if (predictedTotal == 0) 0.0 else truePositives.toDouble() / predictedTotal
            val recall = if (labelledTotal == 0) 0.0 else truePositives.toDouble() / labelledTotal
            macroRecall += recall
            worstRecall = minOf(worstRecall, recall)
            report.appendLine(
                String.format(
                    Locale.ROOT,
                    "  %-23s precision %.2f  recall %.2f  (%d/%d correct)",
                    category.displayName,
                    precision,
                    recall,
                    truePositives,
                    labelledTotal
                )
            )
        }
        macroRecall /= categories.size

        val accuracy = correct.toDouble() / predictions.size
        report.appendLine()
        report.appendLine(String.format(Locale.ROOT, "Accuracy: %.3f (%d/%d)", accuracy, correct, predictions.size))
        report.appendLine(String.format(Locale.ROOT, "Macro recall: %.3f   worst category recall: %.2f", macroRecall, worstRecall))
        println(report.toString())

        assertTrue("Accuracy should stay at or above 0.80, was $accuracy", accuracy >= 0.80)
        assertTrue("Macro recall should stay at or above 0.75, was $macroRecall", macroRecall >= 0.75)
        assertTrue("Every category should keep a recall of at least 0.40, worst was $worstRecall", worstRecall >= 0.40)
    }

    /**
     * The same messages through the parser, which is what the phone actually runs: the model's
     * answer, a word that names the shop, and the user's own corrections.
     *
     * The word list was built with these messages in front of it, so this is a floor that catches a
     * regression rather than an estimate of accuracy on messages nobody has seen. On the same 60
     * messages the model alone gets 52 right and sends 11 to Miscellaneous; with the words, 60 are
     * right and only the six that really are Miscellaneous land there.
     */
    @Test
    fun theParserPlacesMoreOfTheseCorrectlyThanTheModelAlone() {
        val samples = loadSamples()
        val parser = BankSmsParser(NaiveBayesClassifier())

        var correct = 0
        var miscellaneous = 0
        val misses = StringBuilder()
        for (sample in samples) {
            val parsed = parser.parse(sample.sms)
            if (parsed.predictedCategory == sample.expected) {
                correct++
            } else {
                misses.appendLine(
                    "  expected ${sample.expected.displayName}, " +
                        "got ${parsed.predictedCategory.displayName}: ${sample.sms}"
                )
            }
            if (parsed.predictedCategory == ExpenseCategory.MISCELLANEOUS) miscellaneous++
        }

        val accuracy = correct.toDouble() / samples.size
        println(
            "Parser over the same ${samples.size} messages: $correct correct " +
                "(${String.format(Locale.ROOT, "%.3f", accuracy)}), $miscellaneous Miscellaneous\n$misses"
        )

        assertTrue("The parser should place at least 90% of these correctly, was $accuracy", accuracy >= 0.90)
        assertTrue("Miscellaneous should stay rare, was $miscellaneous of ${samples.size}", miscellaneous <= 8)
    }

    private fun loadSamples(): List<Sample> {
        val stream = javaClass.classLoader?.getResourceAsStream(CSV_RESOURCE)
            ?: error("Test resource $CSV_RESOURCE is missing from src/test/resources")
        val rows = stream.bufferedReader().use { it.readLines() }.filter { it.isNotBlank() }
        assertTrue("$CSV_RESOURCE needs a header row and at least one sample", rows.size > 1)
        return rows.drop(1).map { line ->
            val fields = parseCsvLine(line)
            assertEquals("Every row of $CSV_RESOURCE needs an sms and a category: $line", 2, fields.size)
            val label = fields[1].trim()
            val expected = ExpenseCategory.entries.firstOrNull { it.name.equals(label, ignoreCase = true) }
                ?: error("Unknown category '$label' in $CSV_RESOURCE")
            Sample(fields[0], expected)
        }
    }

    /**
     * Minimal RFC 4180 reader for one line: fields are separated by commas, a field may be wrapped
     * in double quotes, and a doubled quote inside a quoted field is a literal quote.
     */
    private fun parseCsvLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                inQuotes && char == '"' && index + 1 < line.length && line[index + 1] == '"' -> {
                    current.append('"')
                    index++
                }
                char == '"' -> inQuotes = !inQuotes
                char == ',' && !inQuotes -> {
                    fields.add(current.toString())
                    current.clear()
                }
                else -> current.append(char)
            }
            index++
        }
        fields.add(current.toString())
        return fields
    }

    companion object {
        private const val CSV_RESOURCE = "sms_eval.csv"
    }
}
