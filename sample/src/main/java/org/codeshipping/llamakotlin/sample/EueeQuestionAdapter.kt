package org.codeshipping.llamakotlin.sample

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class EueeQuestionAdapter(
    private val onQuestionSelected: (EueeQuestion) -> Unit
) : RecyclerView.Adapter<EueeQuestionAdapter.QuestionViewHolder>() {

    private val questions = mutableListOf<EueeQuestion>()

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QuestionViewHolder =
        QuestionViewHolder(
            LayoutInflater.from(parent.context)
                .inflate(R.layout.item_euee_question, parent, false)
        )

    override fun onBindViewHolder(holder: QuestionViewHolder, position: Int) {
        holder.bind(questions[position])
    }

    override fun getItemCount(): Int = questions.size

    fun submitQuestions(results: List<EueeQuestion>) {
        questions.clear()
        questions.addAll(results)
        notifyDataSetChanged()
    }

    inner class QuestionViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val metadata: TextView = view.findViewById(R.id.tvQuestionMetadata)
        private val question: TextView = view.findViewById(R.id.tvQuestionPreview)
        private val options: TextView = view.findViewById(R.id.tvQuestionOptions)

        fun bind(item: EueeQuestion) {
            metadata.text = "${item.subject}  •  ${item.stream}  •  ${item.grade}  •  ${item.year}"
            question.text = item.questionText
            options.text = item.optionsPreview()
            itemView.setOnClickListener { onQuestionSelected(item) }
        }
    }
}

private fun EueeQuestion.optionsPreview(): String {
    val options = org.json.JSONObject(optionsJson)
    return listOf("A", "B", "C", "D")
        .mapNotNull { key ->
            options.optString(key).takeIf(String::isNotBlank)?.let { "$key) $it" }
        }
        .joinToString("    ")
}
