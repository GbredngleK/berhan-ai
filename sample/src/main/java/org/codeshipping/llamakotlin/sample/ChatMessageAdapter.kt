package org.codeshipping.llamakotlin.sample

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicLong

data class ChatMessage(
    val role: String,
    val content: String,
    val isComplete: Boolean = true,
    val id: Long = nextMessageId.getAndIncrement()
) {
    companion object {
        private val nextMessageId = AtomicLong()
    }
}

class ChatMessageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val messages = mutableListOf<ChatMessage>()

    override fun getItemViewType(position: Int): Int =
        if (messages[position].role == "user") TYPE_USER else TYPE_ASSISTANT

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_USER) {
            UserViewHolder(
                inflater.inflate(R.layout.item_user_message, parent, false)
            )
        } else {
            AssistantViewHolder(
                inflater.inflate(R.layout.item_assistant_message, parent, false)
            )
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val message = messages[position]
        if (holder is UserViewHolder) {
            holder.message.text = message.content
        } else if (holder is AssistantViewHolder) {
            holder.bind(message)
        }
    }

    override fun getItemCount(): Int = messages.size

    fun addMessage(message: ChatMessage): Int {
        val position = messages.size
        messages.add(message)
        notifyItemInserted(position)
        return position
    }

    fun updateMessage(position: Int, message: ChatMessage) {
        if (position !in messages.indices) return
        messages[position] = message
        notifyItemChanged(position)
    }

    fun clearMessages() {
        val oldSize = messages.size
        messages.clear()
        if (oldSize > 0) {
            notifyItemRangeRemoved(0, oldSize)
        }
    }

    private class UserViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val message: TextView = view.findViewById(R.id.tvUserMessage)
    }

    private class AssistantViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val messageText: TextView = view.findViewById(R.id.tvAssistantMessage)
        private val mathView: WebView = view.findViewById(R.id.webMathMessage)
        private var boundMessageId: Long = -1L

        init {
            mathView.settings.apply {
                javaScriptEnabled = true
                allowFileAccess = true
                cacheMode = WebSettings.LOAD_NO_CACHE
            }
            mathView.setBackgroundColor(Color.TRANSPARENT)
            mathView.isVerticalScrollBarEnabled = false
            mathView.isHorizontalScrollBarEnabled = false
            mathView.overScrollMode = View.OVER_SCROLL_NEVER
            mathView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (url != MATH_RENDERER_URL || boundMessageId < 0) return

                    val boundMessage = messageText.tag as? ChatMessage ?: return
                    val payload = JSONArray().put(
                        JSONObject()
                            .put("role", boundMessage.role)
                            .put("content", boundMessage.content)
                    )
                    val encodedPayload = JSONObject.quote(payload.toString())
                    view.evaluateJavascript(
                        "renderMathContent($encodedPayload)"
                    ) { renderResult ->
                        if (boundMessageId != boundMessage.id) return@evaluateJavascript

                        if (renderResult == "true") {
                            view.evaluateJavascript(
                                "document.documentElement.scrollHeight"
                            ) { heightResult ->
                                val contentHeight = heightResult.toIntOrNull() ?: return@evaluateJavascript
                                val heightPx = (contentHeight * view.resources.displayMetrics.density)
                                    .toInt()
                                    .coerceAtLeast(1)
                                view.layoutParams = view.layoutParams.apply {
                                    height = heightPx
                                }
                                messageText.visibility = View.GONE
                                view.visibility = View.VISIBLE
                            }
                        } else {
                            view.visibility = View.GONE
                            messageText.visibility = View.VISIBLE
                        }
                    }
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest
                ): Boolean = !request.url.toString().startsWith(ASSET_BASE_URL)
            }
        }

        fun bind(message: ChatMessage) {
            boundMessageId = message.id
            messageText.tag = message
            messageText.text = message.content

            if (!message.isComplete || message.content.isBlank()) {
                mathView.stopLoading()
                mathView.tag = null
                mathView.visibility = View.GONE
                messageText.visibility = View.VISIBLE
                return
            }

            if (mathView.tag != message.id) {
                mathView.tag = message.id
                mathView.visibility = View.GONE
                messageText.visibility = View.VISIBLE
                mathView.loadUrl(MATH_RENDERER_URL)
            }
        }
    }

    private companion object {
        const val TYPE_USER = 0
        const val TYPE_ASSISTANT = 1
        const val MATH_RENDERER_URL = "file:///android_asset/katex/math_renderer.html"
        const val ASSET_BASE_URL = "file:///android_asset/katex/"
    }
}
