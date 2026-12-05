package org.codeshipping.llamakotlin.sample

import android.Manifest
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Debug
import android.os.Environment
import android.provider.Settings
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.codeshipping.llamakotlin.LlamaConfig
import org.codeshipping.llamakotlin.LlamaModel
import org.codeshipping.llamakotlin.exception.LlamaException
import org.codeshipping.llamakotlin.sample.databinding.ActivityMainBinding
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: SharedPreferences
    private lateinit var chatAdapter: ChatMessageAdapter
    private lateinit var eueeDatabaseHelper: EueeDatabaseHelper
    private var model: LlamaModel? = null
    private var loadedModelPath: String? = null
    private var generationJob: Job? = null
    private var pendingStorageAction: (() -> Unit)? = null
    private var telemetryStartTimeMs: Long? = null
    private var telemetryTokenCount = 0

    companion object {
        private const val PREFS_NAME = "llama_prefs"
        private const val KEY_MODEL_PATH = "model_path"
        private const val TUTOR_SYSTEM_PROMPT = """
            You are Berhan AI, an expert high school tutor.
            Solve the problem step-by-step using standard formulas.

            STRICT ENCODING RULES (CRITICAL):
            - Use ONLY standard ASCII characters. NEVER output multi-byte symbols like square root (use "sqrt()"), delta (use "delta"), or superscripts (use "^2", "m/s^2").
            - Write formulas cleanly:
              $$ v = u + a*t $$
            - Calculation:
              v = 0 + (2.5 * 6) = 15 m/s
            - Final Answer: 15 m/s

            EXAMPLE:
            Problem: A car starts from rest (u = 0 m/s) and accelerates at 2.5 m/s^2 for 6 seconds. Find final velocity.
            Solution:
            $$ v = u + a*t $$
            Given: u = 0 m/s, a = 2.5 m/s^2, t = 6 s
            Calculation: v = 0 + (2.5 * 6) = 15 m/s
            Final Answer: 15 m/s
        """
        private val LLAMA_STOP_TOKENS = listOf("<|eot_id|>", "<|end_of_text|>", "</s>")
        private val QWEN_STOP_TOKENS = listOf("<|im_end|>", "<|endoftext|>")
        private val MODEL_PATHS = listOf(
            "/sdcard/Download/Qwen2.5-0.5B-Instruct-Q4_K_M.gguf",
            "/sdcard/Download/Llama-3.2-1B-Instruct-Q4_K_M.gguf"
        )
        private val PHYSICS_STARTERS = listOf(
            "A car starts from rest (u = 0 m/s) and accelerates at 2.5 m/s² for 6 seconds. Calculate its final velocity.",
            "Solve the quadratic equation 2x² + 5x - 3 = 0 using the quadratic formula x = (-b ± √(b² - 4ac)) / (2a).",
            "Calculate the pressure exerted by 2.0 moles of ideal gas in a 5.0 L container at 300 K (R = 0.0821 L·atm/(mol·K)).",
            "A product price rises from 20 Birr to 25 Birr, causing demand to drop from 100 to 80 units. Calculate Price Elasticity of Demand (Ed)."
        )
    }

    private val manageStorageAccessLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        resumePendingStorageAction(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                Environment.isExternalStorageManager()
        )
    }

    private val readStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        resumePendingStorageAction(granted)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        window.statusBarColor = Color.parseColor("#0B0F19")
        window.navigationBarColor = Color.parseColor("#0B0F19")
        try {
            binding = ActivityMainBinding.inflate(layoutInflater)
            setContentView(binding.root)
            supportActionBar?.hide()

            prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            eueeDatabaseHelper = EueeDatabaseHelper(applicationContext)

            setupUI()
            updateStatusBadge()
            showVersion()

            // Auto-load last used model
            autoLoadModel()
        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun autoLoadModel() {
        val savedPath = prefs.getString(KEY_MODEL_PATH, null)
        if (savedPath != null) {
            val modelFile = File(savedPath)
            withStorageAccess {
                if (modelFile.exists()) {
                    binding.tvStatus.text = "Auto-loading last model..."
                    loadModel(savedPath)
                } else {
                    prefs.edit().remove(KEY_MODEL_PATH).apply()
                    binding.tvStatus.text = "Previous model not found. Please select a new model."
                }
            }
        }
    }

    private fun setupUI() {
        chatAdapter = ChatMessageAdapter()
        binding.chatRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = chatAdapter
            setHasFixedSize(false)
            itemAnimator = null
        }

        binding.btnLoadModel.setOnClickListener {
            loadModelFromDeviceStorage()
        }

        binding.btnExamBank.setOnClickListener {
            showExamBank()
        }

        binding.btnAbout.setOnClickListener {
            showAboutDialog()
        }

        binding.btnGenerate.setOnClickListener {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(binding.etPrompt.windowToken, 0)
            val prompt = binding.etPrompt.text.toString()
            if (prompt.isBlank()) {
                Toast.makeText(this, "Please enter a prompt", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            generateResponse(prompt)
        }

        binding.btnCancel.setOnClickListener {
            cancelGeneration()
        }

        binding.btnClear.setOnClickListener {
            chatAdapter.clearMessages()
            Toast.makeText(this, "Conversation cleared", Toast.LENGTH_SHORT).show()
        }

        binding.chipKinematics.setOnClickListener {
            insertPhysicsPrompt(PHYSICS_STARTERS[0])
        }
        binding.chipNewton.setOnClickListener {
            insertPhysicsPrompt(PHYSICS_STARTERS[1])
        }
        binding.chipOhm.setOnClickListener {
            insertPhysicsPrompt(PHYSICS_STARTERS[2])
        }
        binding.chipWork.setOnClickListener {
            insertPhysicsPrompt(PHYSICS_STARTERS[3])
        }
    }

    private fun updateStatusBadge() {
        val badgeText = "● OFFLINE • 0 KB DATA"
        val builder = SpannableStringBuilder(badgeText)
        builder.setSpan(
            ForegroundColorSpan(Color.parseColor("#10B981")),
            0,
            1,
            SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        builder.setSpan(
            ForegroundColorSpan(Color.parseColor("#10B981")),
            1,
            badgeText.length,
            SpannableStringBuilder.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        binding.tvStatusBadge.text = builder
    }

    private fun showExamBank() {
        val dialog = BottomSheetDialog(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B0F19"))
            setPadding(dp(16), dp(18), dp(16), dp(12))
        }

        val title = TextView(this).apply {
            text = "EUEE Exam Bank"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 20f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        content.addView(title, matchWrapParams())

        val subtitle = TextView(this).apply {
            text = "Search offline practice questions by subject or topic"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(12))
        }
        content.addView(subtitle, matchWrapParams())

        val searchField = EditText(this).apply {
            hint = "Search past exam questions (e.g. projectile, elasticity)..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundResource(R.drawable.bg_chat_input)
        }
        content.addView(
            searchField,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        )

        val status = TextView(this).apply {
            text = "Loading local question bank..."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        content.addView(status, matchWrapParams())

        val results = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            itemAnimator = null
        }
        val resultAdapter = EueeQuestionAdapter { question ->
            dialog.dismiss()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(searchField.windowToken, 0)
            val prompt = question.toTutorPrompt()
            binding.etPrompt.setText(prompt)
            generateResponse(prompt)
        }
        results.adapter = resultAdapter
        content.addView(
            results,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val sheetHeight = (resources.displayMetrics.heightPixels * 0.78f)
            .toInt()
            .coerceAtLeast(dp(420))
        dialog.setContentView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                sheetHeight
            )
        )
        dialog.setOnShowListener {
            val bottomSheet = dialog.findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            )
            bottomSheet?.setBackgroundColor(Color.TRANSPARENT)
        }
        dialog.window?.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        )

        var searchJob: Job? = null
        fun searchQuestions(query: String) {
            searchJob?.cancel()
            searchJob = lifecycleScope.launch {
                delay(180)
                try {
                    val matches = withContext(Dispatchers.IO) {
                        eueeDatabaseHelper.search(query)
                    }
                    if (dialog.isShowing) {
                        resultAdapter.submitQuestions(matches)
                        status.setTextColor(Color.parseColor("#94A3B8"))
                        status.text = if (matches.isEmpty()) {
                            "No matching questions. Try another subject or topic."
                        } else {
                            "${matches.size} question${if (matches.size == 1) "" else "s"} • Tap one to solve"
                        }
                    }
                } catch (error: SQLiteException) {
                    if (dialog.isShowing) {
                        status.text = "Unable to search the local question bank: ${error.message}"
                        status.setTextColor(Color.parseColor("#FCA5A5"))
                        resultAdapter.submitQuestions(emptyList())
                    }
                }
            }
        }

        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuestions(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        dialog.setOnDismissListener { searchJob?.cancel() }
        dialog.show()
        searchQuestions("")
    }

    private fun showAboutDialog() {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(20), dp(24), dp(12))
        }

        fun addText(
            text: String,
            sizeSp: Float,
            color: Int,
            bold: Boolean = false,
            topMarginDp: Int = 0
        ) {
            val textView = TextView(this).apply {
                this.text = text
                setTextColor(color)
                textSize = sizeSp
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
                setLineSpacing(dp(2).toFloat(), 1f)
            }
            content.addView(
                textView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(topMarginDp) }
            )
        }

        addText("Berhan AI (ብርሃን) v1.0", 20f, Color.WHITE, bold = true)
        addText(
            "The Grid-Independent Edge STEM Engine",
            14f,
            Color.parseColor("#38BDF8"),
            topMarginDp = 4
        )
        addText(
            "Engineered by: Gbredngle Kassaw",
            15f,
            Color.WHITE,
            bold = true,
            topMarginDp = 18
        )
        addText(
            "Lead Physics Instructor | Electrical & Computer Engineering",
            13f,
            Color.parseColor("#CBD5E1"),
            topMarginDp = 4
        )
        addText(
            "Built under strict \$0 budget & 0 KB data constraints for rural Ethiopian education.",
            14f,
            Color.parseColor("#E2E8F0"),
            topMarginDp = 16
        )
        addText(
            "SPECIFICATIONS",
            12f,
            Color.parseColor("#10B981"),
            bold = true,
            topMarginDp = 18
        )
        addText(
            "• 100% Offline • 0 KB Mobile Data\n" +
                "• Quantized ARM64 On-Device SLM (llama.cpp)\n" +
                "• Embedded Relational Question Bank & Local KaTeX Math",
            14f,
            Color.parseColor("#CBD5E1"),
            topMarginDp = 8
        )

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(content)
        }
        val dialog = MaterialAlertDialogBuilder(this)
            .setView(scrollView)
            .setPositiveButton("Got it", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(
                GradientDrawable().apply {
                    setColor(Color.parseColor("#0F172A"))
                    cornerRadius = dp(18).toFloat()
                }
            )
            dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setTextColor(Color.parseColor("#38BDF8"))
        }
        dialog.show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun matchWrapParams() =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

    private fun showVersion() {
        try {
            binding.tvStatus.text = "Library: ${LlamaModel.Companion.getVersion()}"
        } catch (e: UnsatisfiedLinkError) {
            binding.tvStatus.text = "Native library not loaded"
        }
    }

    private fun loadModelFromDeviceStorage() {
        withStorageAccess {
            val modelFile = MODEL_PATHS
                .asSequence()
                .map(::File)
                .firstOrNull { it.isFile }

            if (modelFile == null) {
                binding.tvStatus.text =
                    "No supported model found in /sdcard/Download."
                Toast.makeText(
                    this,
                    "Place one of the supported GGUF models in Downloads.",
                    Toast.LENGTH_LONG
                ).show()
                return@withStorageAccess
            }

            loadModel(modelFile.absolutePath)
        }
    }

    private fun withStorageAccess(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (Environment.isExternalStorageManager()) {
                action()
            } else {
                pendingStorageAction = action
                binding.tvStatus.text = "Allow all files access to load models from Downloads."
                manageStorageAccessLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        } else if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            action()
        } else {
            pendingStorageAction = action
            readStoragePermissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun resumePendingStorageAction(granted: Boolean) {
        val action = pendingStorageAction
        pendingStorageAction = null

        if (granted) {
            action?.invoke()
        } else {
            binding.tvStatus.text = "Storage access is required to load a model from Downloads."
            binding.btnLoadModel.isEnabled = true
            Toast.makeText(
                this,
                "Grant storage access, then try loading the model again.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun loadModel(modelPath: String) {
        binding.tvStatus.text = "Loading model..."
        binding.btnLoadModel.isEnabled = false
        binding.btnGenerate.isEnabled = false

        lifecycleScope.launch {
            try {
                model?.close()
                model = null
                loadedModelPath = null

                model = LlamaModel.Companion.load(modelPath) {
                    // Bound context and generation memory for phones with a sub-700 MB app budget.
                    contextSize = 2048
                    threads = 4
                    // Native llama.cpp mmaps GGUF pages from this path instead of copying weights into the managed heap.
                    useMmap = true
                    temperature = 0.05f
                    topP = 0.85f
                    topK = 40
                    repeatPenalty = 1.25f
                    maxTokens = 384
                }
                loadedModelPath = modelPath

                // Save model path for auto-loading
                prefs.edit().putString(KEY_MODEL_PATH, modelPath).apply()

                binding.tvStatus.text = "Ready (Fresh Context)"
                binding.btnGenerate.isEnabled = true
                Toast.makeText(this@MainActivity, "Model loaded successfully!", Toast.LENGTH_SHORT).show()

            } catch (e: LlamaException.ModelNotFound) {
                binding.tvStatus.text = "Error: Model not found"
                Toast.makeText(this@MainActivity, "Model file not found: ${e.path}", Toast.LENGTH_LONG).show()
            } catch (e: LlamaException.ModelLoadError) {
                binding.tvStatus.text = "Error: ${e.message}"
                Toast.makeText(this@MainActivity, "Failed to load model: ${e.message}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                binding.tvStatus.text = "Error: ${e.message}"
                Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                binding.btnLoadModel.isEnabled = true
                binding.btnGenerate.isEnabled = model != null
            }
        }
    }

    private fun generateResponse(userMessage: String) {
        val currentModel = model
        if (currentModel == null) {
            Toast.makeText(this, "Please load a model first", Toast.LENGTH_SHORT).show()
            return
        }

        telemetryStartTimeMs = null
        telemetryTokenCount = 0
        updateTelemetryText()

        chatAdapter.addMessage(ChatMessage("user", userMessage))
        scrollChatToBottom()

        val isQwenModel = loadedModelPath
            ?.substringAfterLast('/')
            ?.startsWith("Qwen", ignoreCase = true) == true
        val formattedPrompt = formatTutorPrompt(userMessage, isQwenModel)
        val stopTokens = if (isQwenModel) QWEN_STOP_TOKENS else LLAMA_STOP_TOKENS

        binding.btnGenerate.isEnabled = false
        binding.btnGenerate.text = "Solving..."
        binding.btnLoadModel.isEnabled = false
        binding.btnCancel.isEnabled = true
        binding.btnClear.isEnabled = false
        binding.tvStatus.text = "Generating..."

        val responseBuilder = StringBuilder()
        var assistantMessage = ChatMessage(
            role = "assistant",
            content = "",
            isComplete = false
        )
        val assistantPosition = chatAdapter.addMessage(assistantMessage)
        scrollChatToBottom()
        var stopTokenDetected = false

        generationJob = lifecycleScope.launch {
            try {
                currentModel.generateStream(
                    formattedPrompt,
                    LlamaConfig().apply {
                        temperature = 0.05f
                        topP = 0.85f
                        topK = 40
                        repeatPenalty = 1.25f
                        maxTokens = 384
                    }
                )
                    .collect { token ->
                        if (stopTokenDetected) return@collect

                        responseBuilder.append(token)
                        val stopPosition = findStopTokenPosition(responseBuilder, stopTokens)
                        if (stopPosition >= 0) {
                            responseBuilder.setLength(stopPosition)
                            stopTokenDetected = true
                            currentModel.cancelGeneration()
                        }

                        telemetryTokenCount += 1
                        if (telemetryStartTimeMs == null) {
                            telemetryStartTimeMs = System.currentTimeMillis()
                        }
                        val visibleLength = if (stopTokenDetected) {
                            responseBuilder.length
                        } else {
                            safeVisibleLength(responseBuilder, stopTokens)
                        }
                        withContext(Dispatchers.Main) {
                            assistantMessage = assistantMessage.copy(
                                content = responseBuilder.substring(0, visibleLength)
                            )
                            chatAdapter.updateMessage(assistantPosition, assistantMessage)
                            updateTelemetryText()
                            scrollChatToBottom()
                        }
                    }

                assistantMessage = assistantMessage.copy(
                    content = responseBuilder.toString().trimEnd(),
                    isComplete = true
                )
                chatAdapter.updateMessage(assistantPosition, assistantMessage)
                scrollChatToBottom()

                binding.tvStatus.text = "Ready (Fresh Context)"
                binding.etPrompt.text.clear()

            } catch (e: CancellationException) {
                if (!stopTokenDetected) {
                    binding.tvStatus.text = "Generation cancelled"
                }
                throw e
            } catch (e: LlamaException.GenerationCancelled) {
                binding.tvStatus.text = "Generation cancelled"
            } catch (e: IllegalArgumentException) {
                binding.tvStatus.text = "Invalid generated output: ${e.message}"
            } catch (e: RuntimeException) {
                binding.tvStatus.text = "Generation error: ${e.message}"
            } catch (e: Exception) {
                binding.tvStatus.text = "Error: ${e.message}"
            } finally {
                if (!assistantMessage.isComplete) {
                    assistantMessage = assistantMessage.copy(isComplete = true)
                    chatAdapter.updateMessage(assistantPosition, assistantMessage)
                    scrollChatToBottom()
                }
                binding.btnGenerate.text = "Send"
                binding.btnGenerate.isEnabled = true
                binding.btnLoadModel.isEnabled = true
                binding.btnCancel.isEnabled = false
                binding.btnClear.isEnabled = true
            }
        }
    }

    private fun updateTelemetryText() {
        val startTimeMs = telemetryStartTimeMs
        val tokenRate = if (startTimeMs != null && startTimeMs < System.currentTimeMillis()) {
            val elapsedSeconds = ((System.currentTimeMillis() - startTimeMs) / 1000.0)
            if (elapsedSeconds > 0.0) telemetryTokenCount / elapsedSeconds else 0.0
        } else {
            0.0
        }

        val memoryInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memoryInfo)
        val ramMb = memoryInfo.totalPss / 1024

        binding.tvTelemetry.text = String.format(
            Locale.US,
            "[ %.1f Tok/s | RAM: %d MB ]",
            tokenRate,
            ramMb
        )
    }

    private fun insertPhysicsPrompt(problem: String) {
        val currentText = binding.etPrompt.text?.toString().orEmpty()
        val newText = if (currentText.isBlank()) problem else "$currentText\n\n$problem"
        binding.etPrompt.setText(newText)
        binding.etPrompt.setSelection(newText.length)
        binding.etPrompt.requestFocus()
    }

    private fun scrollChatToBottom() {
        val lastPosition = chatAdapter.itemCount - 1
        if (lastPosition >= 0) {
            binding.chatRecyclerView.post {
                binding.chatRecyclerView.smoothScrollToPosition(lastPosition)
            }
        }
    }

    private fun cancelGeneration() {
        model?.cancelGeneration()
        generationJob?.cancel()
        binding.tvStatus.text = "Cancelled"
    }

    private fun formatTutorPrompt(userQuery: String, isQwenModel: Boolean): String {
        val systemPrompt = TUTOR_SYSTEM_PROMPT.trimIndent()
        return if (isQwenModel) {
            "<|im_start|>system\n$systemPrompt<|im_end|>\n" +
                "<|im_start|>user\n$userQuery<|im_end|>\n" +
                "<|im_start|>assistant\n"
        } else {
            "<|begin_of_text|><|start_header_id|>system<|end_header_id|>\n" +
                "$systemPrompt<|eot_id|>" +
                "<|start_header_id|>user<|end_header_id|>\n" +
                "$userQuery<|eot_id|>" +
                "<|start_header_id|>assistant<|end_header_id|>\n"
        }
    }

    private fun findStopTokenPosition(output: StringBuilder, stopTokens: List<String>): Int =
        stopTokens.mapNotNull { stopToken ->
            output.indexOf(stopToken).takeIf { it >= 0 }
        }.minOrNull() ?: -1

    private fun safeVisibleLength(output: StringBuilder, stopTokens: List<String>): Int {
        return stopTokens
            .flatMap { stopToken ->
                (1 until stopToken.length).map { prefixLength ->
                    stopToken.substring(0, prefixLength)
                }
            }
            .filter { prefix -> output.endsWith(prefix) }
            .maxOfOrNull(String::length)
            ?.let { output.length - it }
            ?: output.length
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::eueeDatabaseHelper.isInitialized) {
            eueeDatabaseHelper.close()
        }
        model?.close()
    }
}