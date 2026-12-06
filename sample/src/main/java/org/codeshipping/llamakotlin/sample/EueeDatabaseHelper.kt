package org.codeshipping.llamakotlin.sample

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject

data class EueeQuestion(
    val id: String,
    val subject: String,
    val stream: String,
    val grade: String,
    val year: String,
    val questionText: String,
    val optionsJson: String,
    val correctAnswer: String,
    val explanation: String,
    val formulaTags: String
) {
    fun toTutorPrompt(): String {
        val options = JSONObject(optionsJson)
        val choices = listOf("A", "B", "C", "D").mapNotNull { key ->
            options.optString(key).takeIf(String::isNotBlank)?.let { "$key) $it" }
        }
        return buildString {
            append("EUEE-style practice question (${subject}, ${grade}, ${year}):\n")
            append(questionText)
            if (choices.isNotEmpty()) {
                append("\n\n")
                append(choices.joinToString("\n"))
            }
            append("\n\nSolve the question and explain your reasoning.")
        }
    }
}

class EueeDatabaseHelper(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_NAME (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                subject TEXT,
                stream TEXT,
                grade TEXT,
                year TEXT,
                question_text TEXT,
                options_json TEXT,
                correct_answer TEXT,
                explanation TEXT,
                formula_tags TEXT
            )
            """.trimIndent()
        )
        seedQuestions(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE_NAME")
        onCreate(db)
    }

    fun search(query: String, limit: Int = MAX_RESULTS): List<EueeQuestion> {
        val database = readableDatabase
        val likeQuery = "%$query%"
        // The bank is small; LIKE avoids vendor-specific SQLite FTS availability differences on Samsung devices.
        val sql = """
            SELECT * FROM $TABLE_NAME
            WHERE question_text LIKE ?
               OR formula_tags LIKE ?
               OR subject LIKE ?
            ORDER BY subject ASC, year DESC
            LIMIT ?
        """.trimIndent()

        return database.rawQuery(
            sql,
            arrayOf(
                likeQuery,
                likeQuery,
                likeQuery,
                limit.coerceIn(1, MAX_RESULTS).toString()
            )
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        EueeQuestion(
                            id = cursor.getString(0),
                            subject = cursor.getString(1),
                            stream = cursor.getString(2),
                            grade = cursor.getString(3),
                            year = cursor.getString(4),
                            questionText = cursor.getString(5),
                            optionsJson = cursor.getString(6),
                            correctAnswer = cursor.getString(7),
                            explanation = cursor.getString(8),
                            formulaTags = cursor.getString(9)
                        )
                    )
                }
            }
        }
    }

    private fun seedQuestions(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            QUESTIONS.forEach { question ->
                val values = ContentValues().apply {
                    put("subject", question.subject)
                    put("stream", question.stream)
                    put("grade", question.grade)
                    put("year", question.year)
                    put("question_text", question.questionText)
                    put("options_json", JSONObject(question.options).toString())
                    put("correct_answer", question.correctAnswer)
                    put("explanation", question.explanation)
                    put("formula_tags", question.formulaTags)
                }
                db.insertOrThrow(TABLE_NAME, null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private data class SeedQuestion(
        val subject: String,
        val stream: String,
        val grade: String,
        val year: String,
        val questionText: String,
        val options: Map<String, String>,
        val correctAnswer: String,
        val explanation: String,
        val formulaTags: String
    )

    private companion object {
        const val DATABASE_NAME = "euee_exam_bank.db"
        const val DATABASE_VERSION = 3
        const val TABLE_NAME = "euee_questions"
        const val MAX_RESULTS = 100

        val QUESTIONS = listOf(
            SeedQuestion(
                "Physics", "Natural", "Grade 11", "2015 E.C.",
                "A minibus starts from rest and accelerates uniformly at 2 m/s² for 5 s. What is its final speed?",
                mapOf("A" to "5 m/s", "B" to "10 m/s", "C" to "15 m/s", "D" to "20 m/s"),
                "B", "Use v = u + at with u = 0 m/s: v = 0 + (2)(5) = 10 m/s.",
                "kinematics, acceleration, final velocity"
            ),
            SeedQuestion(
                "Physics", "Natural", "Grade 12", "2016 E.C.",
                "A 4 kg object experiences a net horizontal force of 12 N on a smooth surface. What is its acceleration?",
                mapOf("A" to "0.33 m/s²", "B" to "3 m/s²", "C" to "8 m/s²", "D" to "48 m/s²"),
                "B", "Newton's second law gives a = F/m = 12/4 = 3 m/s².",
                "Newton's laws, force, mass, acceleration"
            ),
            SeedQuestion(
                "Physics", "Natural", "Grade 12", "2015 E.C.",
                "A 6 Ω resistor is connected across a 12 V battery. What current flows through the resistor?",
                mapOf("A" to "0.5 A", "B" to "2 A", "C" to "6 A", "D" to "72 A"),
                "B", "Ohm's law gives I = V/R = 12/6 = 2 A.",
                "electric circuits, Ohm's law, current, resistance"
            ),
            SeedQuestion(
                "Mathematics", "Natural", "Grade 11", "2015 E.C.",
                "The quadratic equation x² - 5x + 6 = 0 has which pair of roots?",
                mapOf("A" to "1 and 6", "B" to "-2 and -3", "C" to "2 and 3", "D" to "-1 and -6"),
                "C", "Factor as (x - 2)(x - 3) = 0, so x = 2 or x = 3.",
                "quadratic equations, roots, factorization"
            ),
            SeedQuestion(
                "Mathematics", "Natural", "Grade 12", "2016 E.C.",
                "If f(x) = 3x² - 4x + 1, what is f'(2)?",
                mapOf("A" to "4", "B" to "8", "C" to "10", "D" to "12"),
                "B", "Differentiate: f'(x) = 6x - 4. Therefore f'(2) = 12 - 4 = 8.",
                "derivatives, differentiation, polynomial"
            ),
            SeedQuestion(
                "Mathematics", "Natural", "Grade 12", "2015 E.C.",
                "For positive x, solve log₂(x) + log₂(4) = 5.",
                mapOf("A" to "4", "B" to "8", "C" to "16", "D" to "32"),
                "B", "log₂(4) = 2, so log₂(x) = 3 and x = 2³ = 8.",
                "logarithms, logarithmic equations, indices"
            ),
            SeedQuestion(
                "Chemistry", "Natural", "Grade 11", "2015 E.C.",
                "An ideal gas has n = 1.0 mol at T = 300 K in a 24.6 L container. Using R = 0.082 L·atm·mol⁻¹·K⁻¹, what is its pressure?",
                mapOf("A" to "0.50 atm", "B" to "1.00 atm", "C" to "2.00 atm", "D" to "24.6 atm"),
                "B", "From PV = nRT, P = nRT/V = (1.0)(0.082)(300)/24.6 = 1.0 atm.",
                "ideal gas law, PV=nRT, pressure, gas laws"
            ),
            SeedQuestion(
                "Chemistry", "Natural", "Grade 11", "2016 E.C.",
                "What is the amount of substance in 18 g of water, H₂O? (H = 1, O = 16 g/mol)",
                mapOf("A" to "0.5 mol", "B" to "1.0 mol", "C" to "2.0 mol", "D" to "18 mol"),
                "B", "M(H₂O) = 2(1) + 16 = 18 g/mol. Thus n = m/M = 18/18 = 1 mol.",
                "molar mass, mole, amount of substance"
            ),
            SeedQuestion(
                "Chemistry", "Natural", "Grade 12", "2015 E.C.",
                "A weak acid HA partially ionizes in water. Which expression gives its acid dissociation constant?",
                mapOf(
                    "A" to "Ka = [HA]/([H⁺][A⁻])",
                    "B" to "Ka = [H⁺][A⁻]/[HA]",
                    "C" to "Ka = [H⁺][HA]/[A⁻]",
                    "D" to "Ka = [A⁻]/([H⁺][HA])"
                ),
                "B", "For HA ⇌ H⁺ + A⁻, the equilibrium expression is Ka = [H⁺][A⁻]/[HA].",
                "acid-base equilibrium, weak acid, Ka, equilibrium"
            ),
            SeedQuestion(
                "Chemistry", "Natural", "Grade 12", "2016 E.C.",
                "For the equilibrium N₂(g) + 3H₂(g) ⇌ 2NH₃(g), what happens when the pressure is increased at constant temperature?",
                mapOf(
                    "A" to "The equilibrium shifts left, toward N₂ and H₂.",
                    "B" to "The equilibrium shifts right, toward NH₃.",
                    "C" to "The equilibrium position does not change.",
                    "D" to "The equilibrium shifts equally in both directions."
                ),
                "B", "Increasing pressure favors the side with fewer gas molecules: 2 mol NH₃ versus 4 mol of N₂ and H₂, so equilibrium shifts right.",
                "chemical equilibrium, Le Chatelier's principle, pressure, Haber process"
            ),
            SeedQuestion(
                "Chemistry", "Natural", "Grade 11", "2016 E.C.",
                "Assuming complete ionization, what is the pH of a 0.01 M HCl solution?",
                mapOf("A" to "1", "B" to "2", "C" to "7", "D" to "12"),
                "B", "HCl is a strong acid, so [H⁺] = 0.01 M = 10⁻² M. pH = −log₁₀[H⁺] = 2.",
                "acids and bases, pH, strong acid, hydrogen ion concentration"
            ),
            SeedQuestion(
                "Biology", "Natural", "Grade 12", "2016 E.C.",
                "In a dihybrid cross AaBb × AaBb, where both genes assort independently and each dominant allele gives a dominant phenotype, what phenotypic ratio is expected among the offspring?",
                mapOf(
                    "A" to "9:3:3:1",
                    "B" to "3:1",
                    "C" to "1:2:1",
                    "D" to "1:1:1:1"
                ),
                "A", "A heterozygous dihybrid cross with independent assortment and complete dominance produces the phenotypic ratio 9:3:3:1.",
                "Mendelian genetics, dihybrid cross, independent assortment, phenotypic ratio"
            ),
            SeedQuestion(
                "Biology", "Natural", "Grade 11", "2016 E.C.",
                "Using the conventional textbook accounting for aerobic respiration, what is the net ATP yield from the complete oxidation of one glucose molecule?",
                mapOf("A" to "2 ATP", "B" to "4 ATP", "C" to "36 ATP", "D" to "38 ATP"),
                "D", "In the classical accounting, net glycolysis yields 2 ATP, the Krebs cycle yields 2 ATP, and oxidative phosphorylation yields 34 ATP: 2 + 2 + 34 = 38 ATP.",
                "cellular respiration, aerobic respiration, ATP yield, glycolysis, Krebs cycle, oxidative phosphorylation"
            ),
            SeedQuestion(
                "Economics", "Social", "Grade 11", "2015 E.C.",
                "The price of a good rises by 10% and quantity demanded falls by 20%. Using percentage changes, what is the absolute price elasticity of demand?",
                mapOf("A" to "0.5", "B" to "1", "C" to "2", "D" to "10"),
                "C", "The absolute elasticity is |%ΔQd/%ΔP| = |-20%/10%| = 2.",
                "price elasticity of demand, elasticity, demand"
            ),
            SeedQuestion(
                "Economics", "Social", "Grade 12", "2016 E.C.",
                "A student uses a free afternoon to attend a study session instead of earning 150 Birr at a part-time job. What is the opportunity cost of attending the session?",
                mapOf("A" to "The value of the next best alternative forgone", "B" to "The total cost of all possible activities", "C" to "The student's transport cost only", "D" to "Zero because the session is free"),
                "A", "Opportunity cost is the value of the best alternative forgone: the 150 Birr wage in this example.",
                "opportunity cost, scarcity, choice"
            ),
            SeedQuestion(
                "Economics", "Social", "Grade 12", "2015 E.C.",
                "An economy's nominal GDP is 600 billion Birr and its GDP deflator is 120. What is real GDP in base-year Birr?",
                mapOf("A" to "400 billion", "B" to "500 billion", "C" to "600 billion", "D" to "720 billion"),
                "B", "Real GDP = nominal GDP ÷ (GDP deflator/100) = 600 ÷ 1.2 = 500 billion Birr.",
                "GDP, real GDP, nominal GDP, GDP deflator"
            )
        )
    }
}
