package com.saber.myapp

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.animation.doOnEnd
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.skydoves.balloon.ArrowOrientation
import com.skydoves.balloon.ArrowPositionRules
import com.skydoves.balloon.Balloon
import com.skydoves.balloon.BalloonAnimation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader


class MainActivity : AppCompatActivity() {

    // =========================================================
    // المتغيرات الرئيسية
    // =========================================================

    private lateinit var scannerHelper: BarcodeScannerHelper
    private lateinit var permissionManager: PermissionManager
    private lateinit var listHandler: ProductListHandler
    private lateinit var databaseHelper: DatabaseHelper

    private val productList = mutableListOf<Product>()
    private companion object {
        const val ALL_CATEGORY = "__ALL__"
    }

    private var currentCategory = ALL_CATEGORY
    private var currentSearchText = ""

    // =========================================================
    // وضع التحديد المتعدد
    // =========================================================

    private var isSelectionMode = false

    // =========================================================
    // المنتج المحدد عبر الضغط المطول
    // =========================================================

    private var selectedProduct: Product? = null

    // =========================================================
    // Balloon الحالي
    // =========================================================

    private var currentBalloon: Balloon? = null


    // =========================================================
    // طلب تصريح التنبيهات (أندرويد 13+) ثم عرض تنبيه الانتهاء
    // =========================================================

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                ExpiryNotificationHelper.showIfNeeded(this, productList)
            }
        }

    private fun showExpiryNotificationOnOpen() {
        if (ExpiryNotificationHelper.countNearExpiry(productList) == 0) return

        if (ExpiryNotificationHelper.hasPermission(this)) {
            ExpiryNotificationHelper.showIfNeeded(this, productList)
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // =========================================================
    // تشغيل شاشة إضافة / تعديل المنتج
    // =========================================================

    private val addProductLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                loadProductsFromDatabase()
                Toast.makeText(
                    this,
                    getString(R.string.product_saved_successfully),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

  private fun showHelpDialog() {

    val dialogView = layoutInflater.inflate(
        R.layout.dialog_help,
        null
    )

    val dialog = AlertDialog.Builder(this)
        .setView(dialogView)
        .create()

    val btnReviewPrivacy =
        dialogView.findViewById<MaterialButton>(R.id.btnReviewPrivacy)

    val btnCloseHelp =
        dialogView.findViewById<MaterialButton>(R.id.btnCloseHelp)

    btnReviewPrivacy.setOnClickListener {
        dialog.dismiss()

        startActivity(
            Intent(this, ConsentActivity::class.java)
                .putExtra("review_mode", true)
        )
    }

    btnCloseHelp.setOnClickListener {
        dialog.dismiss()
    }

    dialog.show()
  }
    // =========================================================
    // onCreate
    // =========================================================

    override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val prefs = getSharedPreferences("app_prefs", MODE_PRIVATE)

    if (!prefs.getBoolean("privacy_accepted", false)) {
        startActivity(Intent(this, ConsentActivity::class.java))
        finish()
        return
    }

    // استعادة الوضع المحفوظ
    val preferences = getSharedPreferences(
        "app_settings",
        MODE_PRIVATE
    )

    val language =
        preferences.getString(
            "language",
            "ar"
        ) ?: "ar"

    AppCompatDelegate.setApplicationLocales(
        LocaleListCompat.forLanguageTags(language)
    )

    val isDarkMode = preferences.getBoolean(
        "dark_mode",
        false
    )

    AppCompatDelegate.setDefaultNightMode(
        if (isDarkMode) {
            AppCompatDelegate.MODE_NIGHT_YES
        } else {
            AppCompatDelegate.MODE_NIGHT_NO
        }
    )

    setContentView(R.layout.activity_main)
          // =====================================================
    // تهيئة مكتبة OpenCV
    // =====================================================
    if (!OpenCVLoader.initLocal()) {
        android.util.Log.e("OpenCV", "Failed to load OpenCV library")
    } else {
        android.util.Log.d("OpenCV", "OpenCV library loaded successfully")
    }



        // =====================================================
        // قاعدة البيانات
        // =====================================================
        databaseHelper = DatabaseHelper(this)

        // =====================================================
        // إعداد قائمة المنتجات
        // =====================================================
        listHandler = ProductListHandler(
            findViewById(R.id.recyclerView),
            onProductClicked = { product ->
                if (!isSelectionMode) {
                    Toast.makeText(
                        this,
                        getString(R.string.long_press_for_options, product.name),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onProductLongClicked = { view, product ->
                if (!isSelectionMode) {
                    showProductBalloon(view, product)
                }
            }
        )

        // =====================================================
        // عناصر البحث والأزرار
        // =====================================================
        val searchField = findViewById<EditText>(R.id.searchField)

        val actionsContainer = findViewById<LinearLayout>(R.id.actionsContainer)
val searchAndActionsBar = findViewById<LinearLayout>(R.id.searchAndActionsBar)
val searchContainer = findViewById<View>(R.id.searchContainer)
val btnMultiSelect = findViewById<ImageView>(R.id.btnMultiSelect)
val btnHelp = findViewById<ImageView>(R.id.btnHelp)

// =====================================================
// زر المساعدة
// =====================================================
btnHelp.setOnClickListener {
    startActivity(Intent(this, HelpActivity::class.java))
}

        // =====================================================
        // زر التحديد المتعدد
        // =====================================================
        btnMultiSelect?.setOnClickListener {
            enterSelectionMode(
                searchField,
                actionsContainer,
                searchAndActionsBar,
                searchContainer
            )
        }
        // =====================================================
        // الضغط على البحث
        // =====================================================
        searchField.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !isSelectionMode) {
                val searchIcon = findViewById<ImageView>(R.id.searchIcon)
                val currentWidth = searchContainer.width
                val actionsWidth = actionsContainer.width
                val margin = (actionsContainer.layoutParams as? LinearLayout.LayoutParams)?.marginStart ?: 0

                // إخفاء محتوى البحث أثناء الحركة حتى لا يظهر اهتزاز
                searchIcon.alpha = 0f
                searchField.alpha = 0f

                // نوقف الوزن مؤقتاً حتى نتحكم بالعرض يدوياً
                val searchParams = searchContainer.layoutParams as LinearLayout.LayoutParams
                searchParams.weight = 0f
                searchContainer.layoutParams = searchParams

                // إخفاء الأزرار بصرياً مع إبقاء مكانها أثناء الحركة
                actionsContainer.alpha = 0f

                val targetWidth = currentWidth + actionsWidth + margin

                ValueAnimator.ofInt(currentWidth, targetWidth).apply {
                    duration = 250
                    interpolator = FastOutSlowInInterpolator()
                    addUpdateListener { animator ->
                        val width = animator.animatedValue as Int
                        val params = searchContainer.layoutParams
                        params.width = width
                        if (params is LinearLayout.LayoutParams) params.weight = 0f
                        searchContainer.layoutParams = params
                    }

                    doOnEnd {
                        // بعد انتهاء التمدد نزيل الأزرار فعلياً
                        actionsContainer.visibility = View.GONE
                        actionsContainer.alpha = 1f

                        // إعادة البحث للوضع المرن الطبيعي
                        val finalParams = searchContainer.layoutParams as LinearLayout.LayoutParams
                        finalParams.width = 0
                        finalParams.weight = 1f
                        searchContainer.layoutParams = finalParams

                        // إظهار محتوى البحث بعد استقرار الحجم
                        searchIcon.alpha = 1f
                        searchField.alpha = 1f

                        searchField.isCursorVisible = true
                        searchField.requestFocus()

                        searchField.postDelayed({
                            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showSoftInput(searchField, InputMethodManager.SHOW_IMPLICIT)
                        }, 100)
                    }
                    start()
                }
            }
        }

        // =====================================================
        // إعداد الماسح
        // =====================================================
        scannerHelper = BarcodeScannerHelper(
            activity = this,
            onScanResult = { barcode ->
                handleBarcodeResult(barcode)
            },
            onScanCancelled = {
                Toast.makeText(this, getString(R.string.scan_cancelled), Toast.LENGTH_SHORT).show()
            }
        )

        // =====================================================
        // إدارة تصريح الكاميرا
        // =====================================================
        permissionManager = PermissionManager(
            activity = this,
            onPermissionGranted = {
                scannerHelper.startScanner()
            },
            onPermissionDenied = {
                Toast.makeText(this, getString(R.string.camera_permission_required), Toast.LENGTH_SHORT).show()
            }
        )

        // =====================================================
        // إعداد الواجهة
        // =====================================================
        setupToolbar()
        setupChips()
        setupSearch()

        // =====================================================
        // زر الإضافة / مسح الباركود
        // =====================================================
        findViewById<FloatingActionButton>(R.id.fab)?.setOnClickListener {
            permissionManager.checkAndRequestCameraPermission()
        }

        findViewById<View>(R.id.btnAbout)?.setOnClickListener {
            showAboutDialog()
        }

        findViewById<View>(R.id.btnSupport)?.setOnClickListener {
            showSupportDialog()
        }

        // =====================================================
        // تحميل المنتجات
        // =====================================================
        loadProductsFromDatabase()

        // تنبيه واحد عند كل فتح للتطبيق (لا يتكرر عند إعادة إنشاء الشاشة)
        if (savedInstanceState == null) {
            showExpiryNotificationOnOpen()
        }
    }



    // =========================================================
    // صفحة من نحن
    // =========================================================

    private fun showAboutDialog() {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val dark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
            setBackgroundColor(if (dark) Color.rgb(30, 30, 30) else Color.WHITE)
        }

        content.addView(ImageView(this).apply {
            setImageResource(R.drawable.super_code_logo)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = getString(R.string.about_company_english_sc)
        }, LinearLayout.LayoutParams(dp(112), dp(112)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(8)
        })

        content.addView(TextView(this).apply {
            text = getString(R.string.about_company_english_sc)
            textSize = 25f
            setTextColor(Color.rgb(66, 165, 245))
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
        })

        content.addView(TextView(this).apply {
            text = getString(R.string.about_company_arabic_sc)
            textSize = 17f
            setTextColor(if (dark) Color.WHITE else Color.rgb(45, 45, 45))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
        })

        content.addView(View(this).apply {
            setBackgroundColor(Color.rgb(33, 150, 243))
        }, LinearLayout.LayoutParams(dp(56), dp(3)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(14)
        })

        content.addView(TextView(this).apply {
            text = getString(R.string.about_description_sc)
            textSize = 15f
            gravity = Gravity.CENTER
            setLineSpacing(dp(5).toFloat(), 1f)
            setTextColor(if (dark) Color.LTGRAY else Color.rgb(75, 75, 75))
        })

        content.addView(TextView(this).apply {
            text = "⌖  " + getString(R.string.about_location_sc)
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(66, 165, 245))
            setPadding(0, dp(16), 0, dp(4))
        })

        AlertDialog.Builder(this)
            .setTitle(R.string.about_dialog_title_sc)
            .setView(content)
            .setPositiveButton(R.string.about_close_sc, null)
            .show()
    }
    // =========================================================
    // صفحة الدعم الفني
    // =========================================================

    private fun showSupportDialog() {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val dark = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            setBackgroundColor(if (dark) Color.rgb(30, 30, 30) else Color.WHITE)
        }

        content.addView(TextView(this).apply {
            text = getString(R.string.support_description_sc)
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(if (dark) Color.WHITE else Color.rgb(45, 45, 45))
            setPadding(0, 0, 0, dp(16))
        })

        val whatsappButton = MaterialButton(this).apply {
            text = getString(R.string.support_whatsapp_sc)
            isAllCaps = false
        }

        val emailButton = MaterialButton(this).apply {
            text = getString(R.string.support_email_sc)
            isAllCaps = false
        }

        content.addView(whatsappButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))

        content.addView(emailButton,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
            })

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.support_title_sc)
            .setView(content)
            .setNegativeButton(R.string.about_close_sc, null)
            .create()

        whatsappButton.setOnClickListener {
            dialog.dismiss()
            openContactIntent(
                Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://wa.me/967774815743"))
            )
        }

        emailButton.setOnClickListener {
            dialog.dismiss()
            openContactIntent(
                Intent(Intent.ACTION_SENDTO,
                    Uri.parse("mailto:swbr8519@gmail.com"))
                    .putExtra(
                        Intent.EXTRA_SUBJECT,
                        getString(R.string.support_email_subject_sc)
                    )
            )
        }

        dialog.show()
    }
    private fun openContactIntent(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(
                this,
                getString(R.string.support_no_handler_sc),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // =========================================================
    // إظهار Balloon عند الضغط المطول
    // =========================================================

    private fun showProductBalloon(
        anchorView: View,
        product: Product
    ) {
        currentBalloon?.dismiss()
        currentBalloon = null

        selectedProduct = product

        val location = IntArray(2)
        anchorView.getLocationOnScreen(location)

        val anchorTop = location[1]
        val anchorBottom = anchorTop + anchorView.height
        val screenHeight = resources.displayMetrics.heightPixels
        val spaceAbove = anchorTop
        val spaceBelow = screenHeight - anchorBottom

        val showBelow = spaceBelow >= spaceAbove
        val arrowOrientation = if (showBelow) ArrowOrientation.TOP else ArrowOrientation.BOTTOM

        val balloon = Balloon.Builder(this)
            .setLayout(R.layout.layout_popup_menu)
            .setArrowSize(10)
            .setArrowOrientation(arrowOrientation)
            .setArrowPositionRules(ArrowPositionRules.ALIGN_ANCHOR)
            .setCornerRadius(16f)
            .setBackgroundColor(Color.parseColor("#F1F3F4"))
            .setElevation(8)
            .setDismissWhenClicked(false)
            .setDismissWhenTouchOutside(true)
            .setBalloonAnimation(BalloonAnimation.FADE)
            .build()

        currentBalloon = balloon
        val menuView = balloon.getContentView()

        // زر التعديل
        menuView.findViewById<android.widget.ImageButton>(R.id.btnActionEdit)?.setOnClickListener {
            selectedProduct?.let { selected ->
               val intent = Intent(this, AddProductActivity::class.java).apply {
    putExtra("BARCODE_EXTRA", selected.barcode)
    putExtra("PRODUCT_ID_EXTRA", selected.id)
    putExtra("IS_EDIT_MODE", true)
               }
                addProductLauncher.launch(intent)
            }
            closeProductBalloon()
        }

        // زر PDF
        menuView.findViewById<android.widget.ImageButton>(R.id.btnActionPdf)?.setOnClickListener {
            val selected = selectedProduct
            closeProductBalloon()

            if (selected != null) {
                exportProductToPdf(selected)
            }
        }

        // زر الطباعة
        menuView.findViewById<android.widget.ImageButton>(R.id.btnActionPrint)?.setOnClickListener {
            selectedProduct?.let { selected ->
                Toast.makeText(this, getString(R.string.print_product, selected.name), Toast.LENGTH_SHORT).show()
            }
            closeProductBalloon()
        }

        // زر الحذف
        menuView.findViewById<android.widget.ImageButton>(R.id.btnActionDelete)?.setOnClickListener {
            val selected = selectedProduct
            closeProductBalloon()
            if (selected != null) {
                showDeleteConfirmationDialog(selected)
            }
        }

        // إظهار Balloon
        if (showBelow) {
            balloon.showAlignBottom(anchorView)
        } else {
            balloon.showAlignTop(anchorView)
        }
    }

// =========================================================
// الدخول إلى وضع التحديد المتعدد
// =========================================================
private fun enterSelectionMode(
    searchField: EditText,
    actionsContainer: LinearLayout,
    searchAndActionsBar: LinearLayout,
    searchContainer: View
) {
    if (isSelectionMode) return
    isSelectionMode = true

    // إخفاء لوحة المفاتيح وفقدان التركيز
    searchField.clearFocus()
    searchField.isCursorVisible = false

    val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    imm?.hideSoftInputFromWindow(searchField.windowToken, 0)

    closeProductBalloon()

    // إخفاء النص وتفريغ البحث
    searchField.setText("")
    searchField.visibility = View.GONE

    // تصغير حقل البحث
    val initialWidth = searchContainer.width
    val targetWidth = dpToPx(52)

    ValueAnimator.ofInt(initialWidth, targetWidth).apply {
        duration = 250
        interpolator = FastOutSlowInInterpolator()

        addUpdateListener { valueAnimator ->
            val animatedValue = valueAnimator.animatedValue as Int

            val params = searchContainer.layoutParams
            params.width = animatedValue

            if (params is LinearLayout.LayoutParams) {
                params.weight = 0f
            }

            searchContainer.layoutParams = params
        }
    }.start()

    // إبقاء الشريط الرئيسي RTL
    searchAndActionsBar.layoutDirection = View.LAYOUT_DIRECTION_RTL

    // إظهار أزرار وضع التحديد
    setupSelectionActions(actionsContainer)
    actionsContainer.visibility = View.VISIBLE

    // العثور على الـ Spaces الموجودة داخل actionsContainer
    // وإخفاؤها حتى تتجمع الأيقونات معًا
    for (i in 0 until actionsContainer.childCount) {
        val child = actionsContainer.getChildAt(i)

        if (child is Space) {
            child.visibility = View.GONE
        }
    }

    // جعل actionsContainer يأخذ المساحة المتبقية
    val actParams = actionsContainer.layoutParams

    if (actParams is LinearLayout.LayoutParams) {
        actParams.width = 0
        actParams.weight = 1f
        actionsContainer.layoutParams = actParams
    }

    // إبقاء محتوى actionsContainer في جهة البداية
    actionsContainer.gravity =
        android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL

    // =====================================================
    // زر الخروج من وضع التحديد
    // =====================================================

    val btnMultiSelect = findViewById<ImageView>(R.id.btnMultiSelect)

    btnMultiSelect?.setImageResource(R.drawable.ic_cancel_circle)

    btnMultiSelect?.setOnClickListener {
        exitSelectionMode()
    }

    listHandler.setSelectionMode(true)
}



    // =========================================================
    // إعداد أزرار وضع التحديد
    // =========================================================

    private fun setupSelectionActions(actionsContainer: LinearLayout) {
        actionsContainer.findViewById<ImageView>(R.id.btnDeleteSelected)?.apply {
            visibility = View.VISIBLE
            setOnClickListener { deleteSelectedProducts() }
        }

        actionsContainer.findViewById<ImageView>(R.id.btnPrintSelected)?.apply {
            visibility = View.VISIBLE
            setOnClickListener { printSelectedProducts() }
        }

        actionsContainer.findViewById<ImageView>(R.id.btnPdfSelected)?.apply {
            visibility = View.VISIBLE
            setOnClickListener { exportSelectedProductsToPdf() }
        }
    }



        // =========================================================
    // الخروج من وضع التحديد المتعدد
    // =========================================================


        private fun exitSelectionMode() {
    if (!isSelectionMode) return

    isSelectionMode = false

    listHandler.clearSelection()
    listHandler.setSelectionMode(false)

    val searchField = findViewById<EditText>(R.id.searchField)
    val actionsContainer = findViewById<LinearLayout>(R.id.actionsContainer)
    val searchContainer = findViewById<View>(R.id.searchContainer)
    val searchAndActionsBar = findViewById<LinearLayout>(R.id.searchAndActionsBar)
    val btnMultiSelect = findViewById<ImageView>(R.id.btnMultiSelect)

    // =====================================================
    // إعادة الشريط إلى RTL
    // =====================================================

    searchAndActionsBar.layoutDirection =
        View.LAYOUT_DIRECTION_RTL

    // =====================================================
    // إعادة زر التحديد إلى حالته الطبيعية
    // =====================================================

    btnMultiSelect.setImageResource(R.drawable.ic_check_box)

    btnMultiSelect.setOnClickListener {
        enterSelectionMode(
            searchField,
            actionsContainer,
            searchAndActionsBar,
            searchContainer
        )
    }

    // =====================================================
    // إخفاء لوحة المفاتيح
    // =====================================================

    searchField.clearFocus()
    searchField.isCursorVisible = false

    val imm =
        getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    imm?.hideSoftInputFromWindow(
        searchField.windowToken,
        0
    )

    // =====================================================
    // إخفاء أزرار العمليات الخاصة بالتحديد
    // =====================================================

    actionsContainer
        .findViewById<ImageView>(R.id.btnDeleteSelected)
        ?.visibility = View.GONE

    actionsContainer
        .findViewById<ImageView>(R.id.btnPrintSelected)
        ?.visibility = View.GONE

    actionsContainer
        .findViewById<ImageView>(R.id.btnPdfSelected)
        ?.visibility = View.GONE

    btnMultiSelect.visibility = View.VISIBLE
    actionsContainer.visibility = View.VISIBLE

    // =====================================================
    // إعادة الـ Spaces إلى وضعها الطبيعي
    // =====================================================

    for (i in 0 until actionsContainer.childCount) {
        val child = actionsContainer.getChildAt(i)

        if (child is Space) {
            child.visibility = View.VISIBLE
        }
    }

    // =====================================================
    // إعادة actionsContainer إلى حجمه الطبيعي
    // =====================================================

    val actParams = actionsContainer.layoutParams

    if (actParams is LinearLayout.LayoutParams) {
        actParams.width = LinearLayout.LayoutParams.WRAP_CONTENT
        actParams.weight = 0f
        actionsContainer.layoutParams = actParams
    }

    // إجبار Android على إعادة قياس الحاوية
    actionsContainer.requestLayout()

    // =====================================================
    // إظهار حقل البحث
    // =====================================================

    searchField.visibility = View.VISIBLE

    // ننتظر إعادة قياس actionsContainer قبل حساب عرض البحث
    actionsContainer.post {

        val initialWidth = searchContainer.width

        val parent = searchContainer.parent as? View ?: return@post
        val parentWidth = parent.width

        val searchParams = searchContainer.layoutParams
        val actionsParams = actionsContainer.layoutParams

        val actionsMargins =
            actionsParams as? android.view.ViewGroup.MarginLayoutParams

        val searchMargins =
            searchParams as? android.view.ViewGroup.MarginLayoutParams

        // =================================================
        // حساب العرض النهائي لحقل البحث
        // =================================================

        val targetWidth =
            parentWidth -
            actionsContainer.measuredWidth -
            (actionsMargins?.marginStart ?: 0) -
            (searchMargins?.marginStart ?: 0) -
            (searchMargins?.marginEnd ?: 0)

        // =================================================
        // تثبيت عرض البحث أثناء الأنيميشن
        // =================================================

        if (searchParams is LinearLayout.LayoutParams) {
            searchParams.width = initialWidth
            searchParams.weight = 0f
            searchContainer.layoutParams = searchParams
        }

        // =================================================
        // توسيع حقل البحث تدريجيًا
        // =================================================

        ValueAnimator.ofInt(
            initialWidth,
            targetWidth
        ).apply {

            duration = 250

            interpolator = FastOutSlowInInterpolator()

            addUpdateListener { animator ->

                val animatedWidth =
                    animator.animatedValue as Int

                val params =
                    searchContainer.layoutParams

                params.width = animatedWidth

                if (params is LinearLayout.LayoutParams) {
                    params.weight = 0f
                }

                searchContainer.layoutParams = params
            }

            doOnEnd {

                // =================================================
                // بعد انتهاء الحركة:
                // إعادة البحث إلى weight = 1
                // ليأخذ كل المساحة المتبقية
                // =================================================

                val finalParams =
                    searchContainer.layoutParams

                if (finalParams is LinearLayout.LayoutParams) {
                    finalParams.width = 0
                    finalParams.weight = 1f
                    searchContainer.layoutParams = finalParams
                }

                searchField.isCursorVisible = true
            }

            start()
        }
    }
        }



    // =========================================================
    // حذف المنتجات المحددة
    // =========================================================

    private fun deleteSelectedProducts() {
    val selectedProducts = listHandler.getSelectedProducts()

    if (selectedProducts.isEmpty()) {
        Toast.makeText(this, getString(R.string.no_product_selected), Toast.LENGTH_SHORT).show()
        return
    }

    AlertDialog.Builder(this)
        .setTitle(getString(R.string.delete_products))
        .setMessage(getString(R.string.delete_selected_confirmation, selectedProducts.size))
        .setNegativeButton(getString(R.string.cancel), null)
        .setPositiveButton(getString(R.string.delete)) { _, _ ->
            for (product in selectedProducts) {
                databaseHelper.deleteProduct(product.id)
            }
            exitSelectionMode()
            loadProductsFromDatabase()
            Toast.makeText(this, getString(R.string.delete_selected_success), Toast.LENGTH_SHORT).show()
        }
        .show()
    }

    // =========================================================
    // تصدير منتج واحد إلى PDF

    private fun createAndOpenProductPdf(product: Product) {

        lifecycleScope.launch {

            try {

                val pdfFile = withContext(Dispatchers.IO) {
                    ProductPdfGenerator(this@MainActivity)
                        .createPdf(product)
                }

                val pdfUri =
                    FileProvider.getUriForFile(
                        this@MainActivity,
                        "com.saber.expiryscanner.fileprovider",
                        pdfFile
                    )

                val intent =
                    Intent(Intent.ACTION_VIEW).apply {

                        setDataAndType(
                            pdfUri,
                            "application/pdf"
                        )

                        addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    }

                startActivity(
                    Intent.createChooser(
                        intent,
                        null
                    )
                )

            } catch (e: Exception) {

                e.printStackTrace()

                Toast.makeText(
                    this@MainActivity,
                    "فشل إنشاء ملف PDF",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // =========================================================

    private var pendingPdfProduct: Product? = null
private var pendingPdfProducts: List<Product>? = null

    private val REQUEST_WRITE_STORAGE = 2001

    private fun exportProductToPdf(product: Product) {

        // Android 10 وما بعده لا يحتاج WRITE_EXTERNAL_STORAGE
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) {

            if (
                checkSelfPermission(
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) != PackageManager.PERMISSION_GRANTED
            ) {

                pendingPdfProduct = product

                requestPermissions(
                    arrayOf(
                        Manifest.permission.WRITE_EXTERNAL_STORAGE
                    ),
                    REQUEST_WRITE_STORAGE
                )

                return
            }
        }

        createAndOpenProductPdf(product)
    }


    // =========================================================
    // طباعة المنتجات المحددة
    // =========================================================

    private fun printSelectedProducts() {
        val selectedProducts = listHandler.getSelectedProducts()
        if (selectedProducts.isEmpty()) {
            Toast.makeText(this, getString(R.string.no_product_selected), Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, getString(R.string.print_selected_products_count, selectedProducts.size), Toast.LENGTH_SHORT).show()
    }


    // =========================================================
    // تصدير المنتجات المحددة إلى PDF
    // =========================================================

    private fun exportSelectedProductsToPdf() {

        val selectedProducts =
            listHandler.getSelectedProducts()

        if (selectedProducts.isEmpty()) {

            Toast.makeText(
                this,
                getString(R.string.no_product_selected),
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        // Android 9 وأقدم يحتاج إذن الكتابة إلى التخزين
        if (
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q &&
            checkSelfPermission(
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {

            pendingPdfProducts = selectedProducts

            requestPermissions(
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_WRITE_STORAGE
            )

            return
        }

        createAndOpenSelectedProductsPdf(selectedProducts)
    }

    private fun createAndOpenSelectedProductsPdf(
        selectedProducts: List<Product>
    ) {

        lifecycleScope.launch {

            try {

                Toast.makeText(
                    this@MainActivity,
                    getString(
                        R.string.export_selected_pdf,
                        selectedProducts.size
                    ),
                    Toast.LENGTH_SHORT
                ).show()

                val pdfFile =
                    withContext(Dispatchers.IO) {

                        ProductPdfGenerator(
                            this@MainActivity
                        ).createPdf(
                            selectedProducts
                        )
                    }

                val pdfUri =
                    FileProvider.getUriForFile(
                        this@MainActivity,
                        "com.saber.expiryscanner.fileprovider",
                        pdfFile
                    )

                val intent =
                    Intent(Intent.ACTION_VIEW).apply {

                        setDataAndType(
                            pdfUri,
                            "application/pdf"
                        )

                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }

                startActivity(
                    Intent.createChooser(
                        intent,
                        null
                    )
                )

            } catch (e: Exception) {

                e.printStackTrace()

                Toast.makeText(
                    this@MainActivity,
                    "فشل إنشاء ملف PDF: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }


    // =========================================================
    // التعامل مع نتيجة الباركود
    // =========================================================

    private fun handleBarcodeResult(barcode: String) {
        if (barcode.isBlank()) return

        val intent = Intent(this, AddProductActivity::class.java).apply {
            putExtra("BARCODE_EXTRA", barcode)
        }
        addProductLauncher.launch(intent)
    }

    // =========================================================
    // إعداد شريط الأدوات
    // =========================================================

    private fun setupToolbar() {
        findViewById<ImageView>(R.id.btnSettings)?.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }


    // =========================================================
    // إعداد التصنيفات
    // =========================================================

    private fun setupChips() {
        val chipGroup = findViewById<ChipGroup>(R.id.chipGroupCategories)
        chipGroup.removeAllViews()

        val categories = databaseHelper.getAllCategories()
        addCategoryChip(chipGroup, ALL_CATEGORY, getString(R.string.all_categories))

        for (category in categories) {
            if (category.isNotBlank() && category != ALL_CATEGORY) {
                addCategoryChip(
                    chipGroup,
                    category,
                    getLocalizedCategoryName(category)
                )
            }
        }
    }
    // =========================================================
    // إضافة Chip للتصنيف
    // =========================================================

    private fun getLocalizedCategoryName(category: String): String {
        return when (category) {
            "عصائر" ->
                getString(R.string.category_juices)

            "مشروبات غازية" ->
                getString(R.string.category_soft_drinks)

            "خضار معلبة ومخللات" ->
                getString(R.string.category_canned_vegetables_pickles)

            "أسماك معلبة" ->
                getString(R.string.category_canned_fish)

            "كيك وبسكويت" ->
                getString(R.string.category_cakes_biscuits)

            "آيسكريم ومثلجات" ->
                getString(R.string.category_ice_cream_frozen)

            else -> category
        }
    }

    private fun addCategoryChip(
        chipGroup: ChipGroup,
        category: String,
        displayName: String = category
    ) {
        val chip = Chip(this).apply {
            text = displayName
            isCheckable = true
            isChecked = category == currentCategory
            setTextColor(Color.BLACK)

            chipStrokeWidth = 0f
            chipStrokeColor = ColorStateList.valueOf(Color.TRANSPARENT)
            chipBackgroundColor = ColorStateList.valueOf(
                Color.parseColor(if (isChecked) "#E8F5E9" else "#F1F3F4")
            )

            setOnClickListener {
                currentCategory = category
                updateCategoryChipColors(chipGroup)
                applyFilters()
            }
        }
        chipGroup.addView(chip)
    }


    // =========================================================
    // تحديث ألوان التصنيفات
    // =========================================================

    private fun updateCategoryChipColors(chipGroup: ChipGroup) {
        for (i in 0 until chipGroup.childCount) {
            val child = chipGroup.getChildAt(i)
            if (child is Chip) {
                child.chipBackgroundColor = ColorStateList.valueOf(
                    Color.parseColor(if (child.isChecked) "#E8F5E9" else "#F1F3F4")
                )
            }
        }
    }

    // =========================================================
    // إعداد البحث
    // =========================================================

    private fun setupSearch() {
        val searchField = findViewById<EditText>(R.id.searchField)

        searchField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                currentSearchText = s?.toString()?.trim() ?: ""
                applyFilters()
            }

            override fun afterTextChanged(s: Editable?) {}
        })
    }


    // =========================================================
    // تطبيق البحث والتصنيف
    // =========================================================

    private fun applyFilters() {
        val searchText = currentSearchText.lowercase().trim()

        val filtered = productList.filter { product ->
            val matchesCategory = currentCategory == ALL_CATEGORY || product.category == currentCategory
            val matchesSearch = searchText.isEmpty() ||
                    product.name.lowercase().contains(searchText) ||
                    product.barcode.lowercase().contains(searchText)

            matchesCategory && matchesSearch
        }

        listHandler.setup(filtered.toMutableList())
        listHandler.setSelectionMode(isSelectionMode)
    }


    // =========================================================
    // تحميل المنتجات من قاعدة البيانات
    // =========================================================

    private fun loadProductsFromDatabase() {
        productList.clear()
        productList.addAll(databaseHelper.getAllProducts())
        setupChips()
        applyFilters()
    }
        // =========================================================
    // إغلاق Balloon
    // =========================================================

    private fun closeProductBalloon() {
        currentBalloon?.dismiss()
        currentBalloon = null
        selectedProduct = null
    }


    // =========================================================
    // تحويل dp إلى px
    // =========================================================

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }


    // =========================================================
    // نافذة تأكيد حذف منتج واحد
    // =========================================================
    private fun showDeleteConfirmationDialog(product: Product) {
    AlertDialog.Builder(this)
        .setTitle(getString(R.string.delete_product))
        .setMessage(getString(R.string.delete_product_confirmation, product.name))
        .setNegativeButton(getString(R.string.cancel), null)
        .setPositiveButton(getString(R.string.delete)) { _, _ ->
            databaseHelper.deleteProduct(product.id)
            loadProductsFromDatabase()
            Toast.makeText(this, getString(R.string.delete_product_success), Toast.LENGTH_SHORT).show()
        }
        .show()
    }

    // =========================================================
    // التعامل مع زر الرجوع
    // =========================================================

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isSelectionMode) {
            exitSelectionMode()
            return
        }

        val searchField = findViewById<EditText>(R.id.searchField)

        if (searchField.hasFocus()) {
            searchField.clearFocus()
            searchField.isCursorVisible = false

            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(searchField.windowToken, 0)

            val actionsContainer = findViewById<LinearLayout>(R.id.actionsContainer)
            actionsContainer.visibility = View.VISIBLE

            val btnMultiSelect = findViewById<ImageView>(R.id.btnMultiSelect)
            btnMultiSelect.visibility = View.VISIBLE

            return
        }

        super.onBackPressed()
    }


    // =========================================================
    // عند إيقاف النشاط
    // =========================================================

    override fun onDestroy() {
        closeProductBalloon()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == REQUEST_WRITE_STORAGE) {

            val product = pendingPdfProduct
            pendingPdfProduct = null

            val products = pendingPdfProducts
            pendingPdfProducts = null

            if (
                grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {

                if (product != null) {
                    createAndOpenProductPdf(product)
                }

                if (products != null) {
                    createAndOpenSelectedProductsPdf(products)
                }

            } else {

                Toast.makeText(
                    this,
                    "يجب السماح بالوصول إلى التخزين لحفظ ملف PDF",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

}

