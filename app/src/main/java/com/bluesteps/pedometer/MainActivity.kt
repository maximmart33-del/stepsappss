package com.bluesteps.pedometer

import android.Manifest
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.common.api.ApiException
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: PrefsManager
    private lateinit var db: StepDatabaseHelper

    private lateinit var topHeader: LinearLayout
    private lateinit var bottomNav: LinearLayout
    private lateinit var contentContainer: LinearLayout
    private lateinit var mainScroll: ScrollView
    private lateinit var periodSwitcher: LinearLayout
    private lateinit var tabDay: TextView
    private lateinit var tabWeek: TextView
    private lateinit var tabMonth: TextView
    private lateinit var btnQuickGoal: TextView

    private lateinit var navHomeLabel: TextView
    private lateinit var navCompareLabel: TextView
    private lateinit var navHistoryLabel: TextView
    private lateinit var navSettingsLabel: TextView

    private var mainTab = "home"
    private var homeSubTab = "day"
    private var selectedDate: LocalDate = LocalDate.now()
    private var selectedWeekMonday: LocalDate = StepUtils.mondayOf(LocalDate.now())
    private var selectedYearMonth: YearMonth = YearMonth.now()
    private var historyFilterYear: Int? = null
    private var authInProgress = false

    private var swipeDownX = 0f
    private var swipeDownY = 0f

    private var activeRingView: CircularProgressView? = null
    private var activeDistTextView: TextView? = null
    private var activeStreakTextView: TextView? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        startStepServiceIfPermitted()
        renderCurrentScreen()
    }

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            val idToken = account?.idToken
            if (idToken != null) {
                CloudSyncManager.signInWithIdToken(this, idToken, db, prefs) { ok, msg ->
                    authInProgress = false
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                    if (ok) {
                        requestNeededPermissions()
                    }
                    renderCurrentScreen(animateFade = true)
                }
            } else {
                authInProgress = false
                Toast.makeText(this, "Не получен токен Google", Toast.LENGTH_SHORT).show()
                renderCurrentScreen()
            }
        } catch (e: ApiException) {
            authInProgress = false
            Toast.makeText(this, "Вход отменён (код ${e.statusCode})", Toast.LENGTH_SHORT).show()
            renderCurrentScreen()
        }
    }

    private val stepReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!CloudSyncManager.isSignedIn(this@MainActivity)) return
            val today = LocalDate.now()
            if (mainTab == "home" && homeSubTab == "day" && selectedDate == today && activeRingView != null) {
                val steps = db.getStepsForDate(StepUtils.todayKey())
                val streaks = db.calculateStreaks(prefs.dailyGoal)
                activeRingView?.steps = steps
                activeDistTextView?.text = StepUtils.formatDistance(steps)
                activeStreakTextView?.text = "${streaks.currentStreak} дн."
            } else {
                renderCurrentScreen()
            }
            CloudSyncManager.syncNow(this@MainActivity, db, prefs, force = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PrefsManager(this)
        db = StepDatabaseHelper(this)

        topHeader = findViewById(R.id.topHeader)
        bottomNav = findViewById(R.id.bottomNav)
        contentContainer = findViewById(R.id.contentContainer)
        mainScroll = findViewById(R.id.mainScroll)
        periodSwitcher = findViewById(R.id.periodSwitcher)
        tabDay = findViewById(R.id.tabDay)
        tabWeek = findViewById(R.id.tabWeek)
        tabMonth = findViewById(R.id.tabMonth)
        btnQuickGoal = findViewById(R.id.btnQuickGoal)

        navHomeLabel = findViewById(R.id.navHomeLabel)
        navCompareLabel = findViewById(R.id.navCompareLabel)
        navHistoryLabel = findViewById(R.id.navHistoryLabel)
        navSettingsLabel = findViewById(R.id.navSettingsLabel)

        setupListeners()
        if (CloudSyncManager.isSignedIn(this)) {
            requestNeededPermissions()
        }
        renderCurrentScreen()
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(
            this,
            stepReceiver,
            IntentFilter(StepCounterService.ACTION_STEPS_UPDATED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (CloudSyncManager.isSignedIn(this)) {
            startStepServiceIfPermitted()
            CloudSyncManager.syncNow(this, db, prefs, force = false) { ok, _ ->
                if (ok) renderCurrentScreen()
            }
        }
        renderCurrentScreen()
    }

    override fun onPause() {
        super.onPause()
        runCatching { unregisterReceiver(stepReceiver) }
    }

    // Глобальный перехват горизонтальных свайпов на главном экране
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (CloudSyncManager.isSignedIn(this) && mainTab == "home") {
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    swipeDownX = ev.x
                    swipeDownY = ev.y
                }
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - swipeDownX
                    val dy = ev.y - swipeDownY
                    if (abs(dx) > dp(46) && abs(dx) > abs(dy) * 1.35f) {
                        // Свайп влево -> вчера/прошлое; свайп вправо -> следующий день (на Сегодня не свайпается)
                        navigatePeriod(forward = dx > 0)
                        return true
                    }
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun startGoogleSignInFlow() {
        if (!CloudSyncManager.isConfigured(this)) {
            Toast.makeText(this, "Добавь google-services.json в папку app/ и пересобери APK", Toast.LENGTH_LONG).show()
            return
        }
        val client = CloudSyncManager.getGoogleSignInClient(this)
        if (client == null) {
            Toast.makeText(this, "Не найден default_web_client_id в google-services.json", Toast.LENGTH_LONG).show()
            return
        }
        authInProgress = true
        renderCurrentScreen()
        googleSignInLauncher.launch(client.signInIntent)
    }

    private fun setupListeners() {
        tabDay.setOnClickListener { homeSubTab = "day"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
        tabWeek.setOnClickListener { homeSubTab = "week"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
        tabMonth.setOnClickListener { homeSubTab = "month"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
        btnQuickGoal.setOnClickListener { showGoalDialog() }

        findViewById<View>(R.id.navHome).setOnClickListener { mainTab = "home"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
        findViewById<View>(R.id.navCompare).setOnClickListener { mainTab = "compare"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
        findViewById<View>(R.id.navHistory).setOnClickListener { mainTab = "history"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
        findViewById<View>(R.id.navSettings).setOnClickListener { mainTab = "settings"; updateHeaderAndNav(); renderCurrentScreen(animateFade = true) }
    }

    private fun navigatePeriod(forward: Boolean) {
        val today = LocalDate.now()
        var changed = false
        when (homeSubTab) {
            "day" -> {
                if (forward) {
                    if (selectedDate.isBefore(today)) { selectedDate = selectedDate.plusDays(1); changed = true }
                } else {
                    selectedDate = selectedDate.minusDays(1); changed = true
                }
            }
            "week" -> {
                val curMon = StepUtils.mondayOf(today)
                if (forward) {
                    if (selectedWeekMonday.isBefore(curMon)) { selectedWeekMonday = selectedWeekMonday.plusWeeks(1); changed = true }
                } else {
                    selectedWeekMonday = selectedWeekMonday.minusWeeks(1); changed = true
                }
            }
            "month" -> {
                val curYm = YearMonth.now()
                if (forward) {
                    if (selectedYearMonth.isBefore(curYm)) { selectedYearMonth = selectedYearMonth.plusMonths(1); changed = true }
                } else {
                    selectedYearMonth = selectedYearMonth.minusMonths(1); changed = true
                }
            }
        }
        if (changed) {
            renderCurrentScreen(slideDir = if (forward) 1 else -1)
        }
    }

    private fun updateHeaderAndNav() {
        periodSwitcher.visibility = if (mainTab == "home") View.VISIBLE else View.GONE

        fun stylePill(tv: TextView, active: Boolean) {
            tv.background = if (active) ContextCompat.getDrawable(this, R.drawable.bg_pill_selected) else null
            tv.setTextColor(Color.parseColor(if (active) "#050B18" else "#94A3B8"))
        }
        stylePill(tabDay, homeSubTab == "day")
        stylePill(tabWeek, homeSubTab == "week")
        stylePill(tabMonth, homeSubTab == "month")

        fun styleNav(tv: TextView, active: Boolean) {
            tv.setTextColor(Color.parseColor(if (active) "#38E8FF" else "#94A3B8"))
            tv.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        }
        styleNav(navHomeLabel, mainTab == "home")
        styleNav(navCompareLabel, mainTab == "compare")
        styleNav(navHistoryLabel, mainTab == "history")
        styleNav(navSettingsLabel, mainTab == "settings")
    }

    private fun requestNeededPermissions() {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) != PackageManager.PERMISSION_GRANTED
        ) list.add(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) list.add(Manifest.permission.POST_NOTIFICATIONS)

        if (list.isNotEmpty()) permissionLauncher.launch(list.toTypedArray())
        else startStepServiceIfPermitted()
    }

    private fun hasActivityPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    }

    private fun startStepServiceIfPermitted() {
        if (hasActivityPermission()) StepCounterService.start(this)
    }

    private fun renderCurrentScreen(slideDir: Int = 0, animateFade: Boolean = false) {
        activeRingView = null
        activeDistTextView = null
        activeStreakTextView = null
        contentContainer.removeAllViews()

        // Обязательный вход через Google перед доступом к приложению
        if (!CloudSyncManager.isSignedIn(this)) {
            topHeader.visibility = View.GONE
            bottomNav.visibility = View.GONE
            renderLoginGate()
            return
        }

        topHeader.visibility = View.VISIBLE
        bottomNav.visibility = View.VISIBLE
        updateHeaderAndNav()

        if (!hasActivityPermission()) {
            val permCard = createCard().apply { orientation = LinearLayout.VERTICAL }
            permCard.addView(makeText("Нужно разрешение на шагомер", 14.5f, "#38E8FF", true))
            permCard.addView(makeText("Разреши доступ к физической активности и уведомлениям, чтобы шаги считались в фоне.", 12f, "#CBD5E1", false).apply {
                setPadding(0, dp(4), 0, dp(10))
            })
            permCard.addView(makeGradientBtn("Выдать разрешения") { requestNeededPermissions() })
            contentContainer.addView(permCard)
        }

        when (mainTab) {
            "home" -> when (homeSubTab) {
                "day" -> renderDayScreen()
                "week" -> renderWeekScreen()
                "month" -> renderMonthScreen()
            }
            "compare" -> renderCompareScreen()
            "history" -> renderHistoryScreen()
            "settings" -> renderSettingsScreen()
        }

        if (slideDir != 0) {
            contentContainer.translationX = dp(34) * slideDir.toFloat()
            contentContainer.alpha = 0.25f
            contentContainer.animate().translationX(0f).alpha(1f).setDuration(210L).start()
        } else if (animateFade) {
            contentContainer.alpha = 0.35f
            contentContainer.animate().alpha(1f).setDuration(180L).start()
        }
    }

    // ==================== 0. ЭКРАН ОБЯЗАТЕЛЬНОГО ВХОДА ЧЕРЕЗ GOOGLE ====================
    private fun renderLoginGate() {
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(48)
                bottomMargin = dp(24)
            }
        }

        val badge = makeText("👣", 44f, "#38E8FF", true).apply {
            gravity = Gravity.CENTER
            background = makeRoundedBg("#2200D2FF", "#6638E8FF", 28)
            layoutParams = LinearLayout.LayoutParams(dp(92), dp(92)).apply {
                bottomMargin = dp(18)
            }
        }
        wrapper.addView(badge)

        wrapper.addView(makeText("BlueSteps", 30f, "#FFFFFF", true).apply { gravity = Gravity.CENTER })
        wrapper.addView(makeText("Вход через аккаунт Google", 14f, "#38E8FF", true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(18))
        })

        val card = createCard().apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        card.addView(makeText(
            "Войди в свой Google-аккаунт, чтобы шаги, ежедневные цели, серии и вся история автоматически сохранялись и синхронизировались на всех устройствах.",
            13f,
            "#CBD5E1",
            false
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(18))
        })

        val btnLabel = if (authInProgress) "⏳ Выполняется вход..." else "G   Войти через Google"
        card.addView(makeGradientBtn(btnLabel) {
            if (!authInProgress) startGoogleSignInFlow()
        })

        if (!CloudSyncManager.isConfigured(this)) {
            card.addView(makeText(
                "⚠️ Для активации входа через Google положи файл google-services.json из Firebase Console в папку app/ и пересобери APK на GitHub.",
                11.5f,
                "#FBBF24",
                false
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, 0)
            })
        }

        wrapper.addView(card)
        contentContainer.addView(wrapper)
    }

    // ==================== 1. ГЛАВНАЯ -> ДЕНЬ ====================
    private fun renderDayScreen() {
        val today = LocalDate.now()
        val key = StepUtils.dateToKey(selectedDate)
        val steps = db.getStepsForDate(key)
        val goal = prefs.dailyGoal
        val streaks = db.calculateStreaks(goal)

        contentContainer.addView(
            buildDateNavRow(
                title = "${StepUtils.formatDateHuman(selectedDate)} ▾",
                subtitle = "$key • нажми или свайпни",
                canNext = selectedDate.isBefore(today),
                onPrev = { navigatePeriod(false) },
                onNext = { navigatePeriod(true) },
                onPick = { showDatePickerDialog() }
            )
        )

        val ring = CircularProgressView(this).apply {
            this.goal = goal
            this.setStepsImmediate(steps)
            layoutParams = LinearLayout.LayoutParams(dp(242), dp(242)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(4)
                bottomMargin = dp(10)
            }
            setOnClickListener { showEditStepsDialog(selectedDate) }
        }
        activeRingView = ring
        contentContainer.addView(ring)

        // 2 карточки: Серия (без «Всего целей») и Дистанция
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        val streakCard = buildMetricCard("🔥 Серия", "${streaks.currentStreak} дн.", "", "#FFFFFF").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(6) }
        }
        activeStreakTextView = streakCard.getChildAt(1) as? TextView

        val distCard = buildMetricCard("📍 Дистанция", StepUtils.formatDistance(steps), "пройдено за день", "#38E8FF").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(6) }
        }
        activeDistTextView = distCard.getChildAt(1) as? TextView

        row.addView(streakCard)
        row.addView(distCard)
        contentContainer.addView(row)

        // Ровная полоска текущей недели (Пн – Вс)
        val mon = StepUtils.mondayOf(selectedDate)
        val weekMap = db.getRecordsBetween(StepUtils.dateToKey(mon), StepUtils.dateToKey(mon.plusDays(6)))
        val stripCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        stripCard.addView(makeText("Эта неделя (Пн – Вс)", 13f, "#E2E8F0", true).apply {
            setPadding(dp(2), 0, 0, dp(10))
        })

        val daysRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        for (i in 0 until 7) {
            val d = mon.plusDays(i.toLong())
            val dSteps = weekMap[StepUtils.dateToKey(d)] ?: 0
            val isSel = d == selectedDate
            val isFuture = d.isAfter(today)
            val met = dSteps >= goal

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setPadding(dp(2), dp(8), dp(2), dp(8))
                alpha = if (isFuture) 0.35f else 1f
                if (isSel) background = makeRoundedBg("#2400D2FF", "#00D2FF", 14)
                setOnClickListener {
                    if (!isFuture) {
                        selectedDate = d
                        renderCurrentScreen()
                    }
                }
            }
            col.addView(makeText(StepUtils.daysShort[i], 11f, if (isSel) "#38E8FF" else "#94A3B8", true).apply { gravity = Gravity.CENTER })
            val dotColor = when {
                met -> "#34D399"
                dSteps > 0 -> "#00D2FF"
                else -> "#475569"
            }
            col.addView(makeText("●", 11f, dotColor, false).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, dp(4))
            })
            col.addView(makeText(StepUtils.formatCompact(dSteps), 10.5f, if (isSel) "#FFFFFF" else "#94A3B8", true).apply { gravity = Gravity.CENTER })
            daysRow.addView(col)
        }
        stripCard.addView(daysRow)
        contentContainer.addView(stripCard)
    }

    // ==================== 2. ГЛАВНАЯ -> НЕДЕЛЯ (КОЛБЫ) ====================
    private fun renderWeekScreen() {
        val curMon = StepUtils.mondayOf(LocalDate.now())
        contentContainer.addView(
            buildDateNavRow(
                title = "${StepUtils.formatWeekRange(selectedWeekMonday)} ▾",
                subtitle = "Свайпай или нажми на дату",
                canNext = selectedWeekMonday.isBefore(curMon),
                onPrev = { navigatePeriod(false) },
                onNext = { navigatePeriod(true) },
                onPick = { showDatePickerDialog() }
            )
        )

        val sun = selectedWeekMonday.plusDays(6)
        val map = db.getRecordsBetween(StepUtils.dateToKey(selectedWeekMonday), StepUtils.dateToKey(sun))
        val days = (0 until 7).map { selectedWeekMonday.plusDays(it.toLong()) }
        val vals = days.map { map[StepUtils.dateToKey(it)] ?: 0 }
        val total = vals.sum()
        val avg = total / 7
        val streaks = db.calculateStreaks(prefs.dailyGoal)

        // Заголовок суммы + пилюля Ø
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        topRow.addView(makeText(StepUtils.formatNum(total), 32f, "#FFFFFF", true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(makeText("Ø ${StepUtils.formatNum(avg)}", 13f, "#38E8FF", true).apply {
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill_container)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        })
        contentContainer.addView(topRow)

        val chartCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        val capsules = WeekCapsulesView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(235))
            setData(days, vals, prefs.dailyGoal)
            onDayClick = { d ->
                selectedDate = d
                homeSubTab = "day"
                renderCurrentScreen(animateFade = true)
            }
        }
        chartCard.addView(capsules)
        contentContainer.addView(chartCard)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        row.addView(buildMetricCard("🔥 Серия", "${streaks.currentStreak} дн.", "", "#FFFFFF").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(6) }
        })
        row.addView(buildMetricCard("📍 Дистанция", StepUtils.formatDistance(total), "за всю неделю", "#38E8FF").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(6) }
        })
        contentContainer.addView(row)
    }

    // ==================== 3. ГЛАВНАЯ -> МЕСЯЦ (КРУЖОЧКИ) ====================
    private fun renderMonthScreen() {
        val curYm = YearMonth.now()
        val mName = "${StepUtils.monthsNom[selectedYearMonth.monthValue - 1]} ${selectedYearMonth.year}"
        contentContainer.addView(
            buildDateNavRow(
                title = "$mName ▾",
                subtitle = "Нажми на кружок дня или свайпни",
                canNext = selectedYearMonth.isBefore(curYm),
                onPrev = { navigatePeriod(false) },
                onNext = { navigatePeriod(true) },
                onPick = { showDatePickerDialog() }
            )
        )

        val first = selectedYearMonth.atDay(1)
        val last = selectedYearMonth.atEndOfMonth()
        val map = db.getRecordsBetween(StepUtils.dateToKey(first), StepUtils.dateToKey(last))
        val total = map.values.sum()
        val activeDays = map.values.count { it > 0 }
        val avg = if (activeDays > 0) total / activeDays else 0
        val streaks = db.calculateStreaks(prefs.dailyGoal)

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        topRow.addView(makeText(StepUtils.formatNum(total), 32f, "#FFFFFF", true).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(makeText("Ø ${StepUtils.formatNum(avg)}", 13f, "#38E8FF", true).apply {
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill_container)
            setPadding(dp(14), dp(6), dp(14), dp(6))
        })
        contentContainer.addView(topRow)

        val calCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        val circles = MonthCirclesView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setData(selectedYearMonth, map, prefs.dailyGoal)
            onDayClick = { d ->
                selectedDate = d
                homeSubTab = "day"
                renderCurrentScreen(animateFade = true)
            }
        }
        calCard.addView(circles)
        contentContainer.addView(calCard)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        row.addView(buildMetricCard("🔥 Серия", "${streaks.currentStreak} дн.", "", "#FFFFFF").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(6) }
        })
        row.addView(buildMetricCard("📍 Дистанция", StepUtils.formatDistance(total), "за весь месяц", "#38E8FF").apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = dp(6) }
        })
        contentContainer.addView(row)
    }

    // ==================== 4. ВКЛАДКА СРАВНЕНИЕ ====================
    private fun renderCompareScreen() {
        val curMon = StepUtils.mondayOf(LocalDate.now())
        val prevMon = curMon.minusWeeks(1)
        val curW = db.getRecordsBetween(StepUtils.dateToKey(curMon), StepUtils.dateToKey(curMon.plusDays(6))).values.sum()
        val prevW = db.getRecordsBetween(StepUtils.dateToKey(prevMon), StepUtils.dateToKey(prevMon.plusDays(6))).values.sum()

        contentContainer.addView(buildCompareCard("Эта неделя vs Прошлая неделя", "Эта неделя", curW, "Прошлая неделя", prevW, "прошлой недели"))

        val curYm = YearMonth.now()
        val prevYm = curYm.minusMonths(1)
        val curM = db.getRecordsBetween(StepUtils.dateToKey(curYm.atDay(1)), StepUtils.dateToKey(curYm.atEndOfMonth())).values.sum()
        val prevM = db.getRecordsBetween(StepUtils.dateToKey(prevYm.atDay(1)), StepUtils.dateToKey(prevYm.atEndOfMonth())).values.sum()

        contentContainer.addView(
            buildCompareCard(
                "Этот месяц vs Прошлый месяц",
                StepUtils.monthsNom[curYm.monthValue - 1],
                curM,
                StepUtils.monthsNom[prevYm.monthValue - 1],
                prevM,
                "прошлого месяца"
            )
        )

        val mm = db.getAllTimeMinMax()
        val recCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        recCard.addView(makeText("Рекорды за всё время", 15f, "#FFFFFF", true).apply { setPadding(0, 0, 0, dp(10)) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(
            buildMiniStat(
                "🏆 Максимум за день",
                mm.maxDay?.let { StepUtils.formatNum(it.steps) } ?: "0",
                "#34D399"
            )
        )
        row.addView(
            buildMiniStat(
                "📉 Минимум за день",
                mm.minDay?.let { StepUtils.formatNum(it.steps) } ?: "0",
                "#E2E8F0"
            )
        )
        recCard.addView(row)
        contentContainer.addView(recCard)
    }

    private fun buildCompareCard(title: String, l1: String, v1: Int, l2: String, v2: Int, suffix: String): LinearLayout {
        val card = createCard().apply { orientation = LinearLayout.VERTICAL }
        card.addView(makeText(title, 15f, "#FFFFFF", true).apply { setPadding(0, 0, 0, dp(10)) })

        val maxV = maxOf(v1, v2, 1)
        fun addBar(label: String, v: Int, colorHex: String) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            r.addView(makeText(label, 12f, colorHex, true).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
            r.addView(makeText(StepUtils.formatNum(v), 12f, colorHex, true))
            card.addView(r)

            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(10)
                }
                max = 100
                progress = ((v.toFloat() / maxV.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
                progressDrawable = ContextCompat.getDrawable(this@MainActivity, R.drawable.widget_progress_drawable)
            }
            card.addView(pb)
        }
        addBar(l1, v1, "#38E8FF")
        addBar(l2, v2, "#94A3B8")

        val diff = v1 - v2
        val pct = if (v2 > 0) ((diff.toFloat() / v2.toFloat()) * 100f).roundToInt() else 100
        val up = diff >= 0
        val badgeText = if (v1 == 0 && v2 == 0) {
            "Пока нет данных для сравнения"
        } else {
            "${if (up) "▲ +" else "▼ -"}${StepUtils.formatNum(abs(diff))} шагов (${if (up) "+" else ""}$pct%) ${if (up) "больше" else "меньше"} $suffix"
        }
        card.addView(makeText(badgeText, 12.5f, if (up) "#34D399" else "#FB7185", true))
        return card
    }

    // ==================== 5. ВКЛАДКА ИСТОРИЯ ====================
    private fun renderHistoryScreen() {
        val mm = db.getAllTimeMinMax()
        val streaks = db.calculateStreaks(prefs.dailyGoal)
        val all = db.getAllRecordsDesc()

        val hero = createCard().apply { orientation = LinearLayout.HORIZONTAL }
        hero.addView(buildMiniStat("Всего шагов", StepUtils.formatLong(mm.totalSteps), "#FFFFFF"))
        hero.addView(buildMiniStat("Целей выполнено", "${streaks.totalGoalsMet}", "#34D399"))
        hero.addView(buildMiniStat("Лучшая серия", "${streaks.bestStreak} дн.", "#38E8FF"))
        contentContainer.addView(hero)

        val years = all.mapNotNull { runCatching { StepUtils.keyToDate(it.date).year }.getOrNull() }.distinct().sortedDescending()
        if (years.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
            }
            row.addView(makeChip("Все годы", historyFilterYear == null) { historyFilterYear = null; renderCurrentScreen() })
            years.forEach { y ->
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
                row.addView(makeChip("$y", historyFilterYear == y) { historyFilterYear = y; renderCurrentScreen() })
            }
            contentContainer.addView(row)
        }

        val filtered = all.filter { historyFilterYear == null || it.date.startsWith(historyFilterYear.toString()) }
        if (filtered.isEmpty()) {
            val empty = createCard().apply { orientation = LinearLayout.VERTICAL }
            empty.addView(makeText("История пока пуста", 15f, "#FFFFFF", true))
            empty.addView(makeText("Сделай первые шаги — каждый день сохранится здесь навсегда.", 12.5f, "#94A3B8", false).apply {
                setPadding(0, dp(4), 0, 0)
            })
            contentContainer.addView(empty)
            return
        }

        val goal = prefs.dailyGoal
        for (rec in filtered) {
            val date = runCatching { StepUtils.keyToDate(rec.date) }.getOrNull() ?: continue
            val met = rec.steps >= goal
            val pct = ((rec.steps.toFloat() / goal.toFloat()) * 100f).roundToInt().coerceIn(0, 100)

            val item = createCard(emerald = met, bottomMarginDp = 8).apply {
                orientation = LinearLayout.VERTICAL
                setOnClickListener {
                    selectedDate = date
                    mainTab = "home"
                    homeSubTab = "day"
                    renderCurrentScreen(animateFade = true)
                }
            }
            val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            top.addView(makeText(StepUtils.formatDateHuman(date), 13.5f, "#FFFFFF", true).apply {
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(
                makeText(
                    "${if (met) "✓ " else ""}${StepUtils.formatNum(rec.steps)} / ${StepUtils.formatNum(goal)}",
                    13.5f,
                    if (met) "#34D399" else "#38E8FF",
                    true
                )
            )
            item.addView(top)
            item.addView(makeText("${StepUtils.formatDistance(rec.steps)} · $pct%", 11.5f, "#94A3B8", false).apply {
                setPadding(0, dp(4), 0, 0)
            })
            contentContainer.addView(item)
        }
    }

    // ==================== 6. ВКЛАДКА НАСТРОЙКИ ====================
    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private fun renderSettingsScreen() {
        // Карточка Google-аккаунта и синхронизации
        val accCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        accCard.addView(makeText("👤 Аккаунт Google и синхронизация", 15f, "#FFFFFF", true))
        accCard.addView(makeText(prefs.userName.ifEmpty { "Пользователь Google" }, 14f, "#38E8FF", true).apply {
            setPadding(0, dp(6), 0, dp(2))
        })
        accCard.addView(makeText(prefs.userEmail.ifEmpty { "Google-аккаунт подключён" }, 12f, "#CBD5E1", false))
        accCard.addView(makeText("Последняя синхронизация: ${prefs.lastSyncTime}", 11.5f, "#34D399", false).apply {
            setPadding(0, dp(4), 0, dp(12))
        })

        val accBtns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        accBtns.addView(makeGradientBtn("🔄 Синхронизировать") {
            Toast.makeText(this, "Синхронизация...", Toast.LENGTH_SHORT).show()
            CloudSyncManager.syncNow(this, db, prefs, force = true) { _, msg ->
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                renderCurrentScreen()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1.3f).apply { marginEnd = dp(8) }
        })
        accBtns.addView(makeOutlineBtn("Выйти") {
            CloudSyncManager.signOut(this, db, prefs) {
                Toast.makeText(this, "Вы вышли из аккаунта", Toast.LENGTH_SHORT).show()
                renderCurrentScreen(animateFade = true)
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 0.8f)
        })
        accCard.addView(accBtns)
        contentContainer.addView(accCard)

        val goalCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        goalCard.addView(makeText("🎯 Ежедневная цель шагов", 15f, "#FFFFFF", true))
        goalCard.addView(makeText("Текущая цель: ${StepUtils.formatNum(prefs.dailyGoal)} шагов", 13f, "#38E8FF", true).apply {
            setPadding(0, dp(4), 0, dp(10))
        })

        val presetsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(10)
            }
        }
        listOf(5000, 10000, 15000, 20000).forEachIndexed { idx, v ->
            if (idx > 0) presetsRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
            val chip = makeChip(StepUtils.formatCompact(v), prefs.dailyGoal == v) { applyNewGoal(v) }
            chip.layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            presetsRow.addView(chip)
        }
        goalCard.addView(presetsRow)
        goalCard.addView(makeGradientBtn("Ввести свою цель") { showGoalDialog() })
        contentContainer.addView(goalCard)

        val lockCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        lockCard.addView(makeText("🔒 Экран блокировки и виджет", 15f, "#FFFFFF", true))

        val swRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }
        swRow.addView(makeText("Показывать шаги на экране блокировки", 13f, "#CBD5E1", false).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val sw = Switch(this).apply {
            isChecked = prefs.lockscreenEnabled
            setOnCheckedChangeListener { _, checked ->
                prefs.lockscreenEnabled = checked
                StepCounterService.refreshNotification(this@MainActivity)
            }
        }
        swRow.addView(sw)
        lockCard.addView(swRow)

        lockCard.addView(makeOutlineBtn("🔔 Настроить показ на экране блокировки") {
            val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, StepCounterService.CHANNEL_ID)
            }
            runCatching { startActivity(intent) }.onFailure {
                startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            }
        })
        lockCard.addView(makeText("💡 Совет для рабочего стола: удерживай палец на экране → «Виджеты» → «BlueSteps Шагомер».", 11.5f, "#94A3B8", false).apply {
            setPadding(0, dp(10), 0, 0)
        })
        contentContainer.addView(lockCard)

        val bgCard = createCard().apply { orientation = LinearLayout.VERTICAL }
        bgCard.addView(makeText("⚡ Стабильная работа в фоне", 15f, "#FFFFFF", true))
        bgCard.addView(makeText("Чтобы Android не останавливал подсчёт шагов, выбери «Нет ограничений» в контроле активности.", 12f, "#94A3B8", false).apply {
            setPadding(0, dp(4), 0, dp(10))
        })
        bgCard.addView(makeOutlineBtn("Открыть настройки приложения") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.fromParts("package", packageName, null)))
        })
        contentContainer.addView(bgCard)
    }

    // ==================== 7. СТИЛЬНЫЕ НЕОНОВЫЕ ДИАЛОГИ ====================
    private fun createNeonDialog(): Pair<Dialog, LinearLayout> {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_dialog_neon)
            setPadding(dp(20), dp(20), dp(20), dp(18))
            minimumWidth = (resources.displayMetrics.widthPixels * 0.86f).toInt()
        }
        dialog.setContentView(root)
        return Pair(dialog, root)
    }

    private fun showGoalDialog() {
        val (dialog, root) = createNeonDialog()
        root.addView(makeText("🎯 Ежедневная цель", 18f, "#FFFFFF", true))
        root.addView(makeText("Выбери готовый вариант или введи своё число", 12f, "#94A3B8", false).apply {
            setPadding(0, dp(4), 0, dp(14))
        })

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(prefs.dailyGoal.toString())
            setSelection(text.length)
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_input_neon)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }

        val presets = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        listOf(5000, 10000, 15000, 20000).forEachIndexed { i, v ->
            if (i > 0) presets.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
            val b = makeChip(StepUtils.formatCompact(v), false) { input.setText(v.toString()); input.setSelection(input.text.length) }
            b.layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            presets.addView(b)
        }
        root.addView(presets)
        root.addView(input)

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(makeOutlineBtn("Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
        })
        btns.addView(makeGradientBtn("Применить") {
            val v = input.text.toString().toIntOrNull()
            if (v != null && v >= 100) {
                applyNewGoal(v)
                dialog.dismiss()
            } else {
                Toast.makeText(this, "Введи число от 100", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.3f)
        })
        root.addView(btns)
        dialog.show()
    }

    private fun showEditStepsDialog(date: LocalDate) {
        val (dialog, root) = createNeonDialog()
        val key = StepUtils.dateToKey(date)
        val cur = db.getStepsForDate(key)

        root.addView(makeText("👟 Изменить шаги", 18f, "#FFFFFF", true))
        root.addView(makeText("${StepUtils.formatDateHuman(date)} ($key)", 12.5f, "#38E8FF", true).apply {
            setPadding(0, dp(4), 0, dp(14))
        })

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(cur.toString())
            setSelection(text.length)
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_input_neon)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        }

        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        listOf(500 to "+500", 1000 to "+1k", 2500 to "+2.5k", 5000 to "+5k").forEachIndexed { i, (delta, lbl) ->
            if (i > 0) quickRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
            val b = makeChip(lbl, false, textColorHex = "#34D399") {
                val nowVal = input.text.toString().toIntOrNull() ?: 0
                val next = (nowVal + delta).coerceAtMost(200000)
                input.setText(next.toString())
                input.setSelection(input.text.length)
            }
            b.layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f)
            quickRow.addView(b)
        }
        root.addView(quickRow)
        root.addView(input)

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(makeOutlineBtn("Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
        })
        btns.addView(makeGradientBtn("Применить") {
            val v = input.text.toString().toIntOrNull()
            if (v != null && v in 0..200000) {
                db.setStepsForDate(key, v)
                StepCounterService.refreshNotification(this)
                StepWidgetProvider.updateAllWidgets(this)
                CloudSyncManager.syncNow(this, db, prefs, force = true)
                renderCurrentScreen()
                dialog.dismiss()
            } else {
                Toast.makeText(this, "Введи число от 0 до 200 000", Toast.LENGTH_SHORT).show()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.3f)
        })
        root.addView(btns)
        dialog.show()
    }

    private fun showDatePickerDialog() {
        val (dialog, root) = createNeonDialog()
        root.addView(makeText("📅 Выбрать дату и год", 18f, "#FFFFFF", true))
        root.addView(makeText("Выбери день, месяц и год", 12f, "#94A3B8", false).apply {
            setPadding(0, dp(4), 0, dp(14))
        })

        val today = LocalDate.now()
        val years = (2020..today.year).toList()
        val months = StepUtils.monthsNom.toList()
        val days = (1..31).map { it.toString() }

        fun makeSpinner(items: List<String>, selectedIndex: Int): Spinner {
            return Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
                setSelection(selectedIndex.coerceIn(0, items.lastIndex))
                setBackgroundResource(R.drawable.bg_input_neon)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
            }
        }

        val spDay = makeSpinner(days, selectedDate.dayOfMonth - 1)
        val spMonth = makeSpinner(months, selectedDate.monthValue - 1)
        val spYear = makeSpinner(years.map { it.toString() }, years.indexOf(selectedDate.year).coerceAtLeast(0))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        }
        row.addView(spDay.apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6) })
        row.addView(spMonth.apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(6) })
        row.addView(spYear)
        root.addView(row)

        root.addView(makeText("Вернуться на сегодня (${StepUtils.todayKey()})", 12.5f, "#38E8FF", true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, dp(14))
            setOnClickListener {
                selectedDate = today
                selectedWeekMonday = StepUtils.mondayOf(today)
                selectedYearMonth = YearMonth.from(today)
                renderCurrentScreen(animateFade = true)
                dialog.dismiss()
            }
        })

        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(makeOutlineBtn("Отмена") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
        })
        btns.addView(makeGradientBtn("Применить") {
            val y = years[spYear.selectedItemPosition]
            val m = spMonth.selectedItemPosition + 1
            val maxD = YearMonth.of(y, m).lengthOfMonth()
            val d = (spDay.selectedItemPosition + 1).coerceAtMost(maxD)
            var picked = LocalDate.of(y, m, d)
            if (picked.isAfter(today)) picked = today
            selectedDate = picked
            selectedWeekMonday = StepUtils.mondayOf(picked)
            selectedYearMonth = YearMonth.from(picked)
            renderCurrentScreen(animateFade = true)
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.3f)
        })
        root.addView(btns)
        dialog.show()
    }

    private fun applyNewGoal(newGoal: Int) {
        prefs.dailyGoal = newGoal
        prefs.goalUpdatedAt = System.currentTimeMillis()
        StepCounterService.refreshNotification(this)
        StepWidgetProvider.updateAllWidgets(this)
        CloudSyncManager.syncNow(this, db, prefs, force = true)
        Toast.makeText(this, "🎯 Цель сохранена: ${StepUtils.formatNum(newGoal)}", Toast.LENGTH_SHORT).show()
        renderCurrentScreen()
    }

    // ==================== 8. ВСПОМОГАТЕЛЬНЫЕ UI-КОМПОНЕНТЫ ====================
    private fun buildDateNavRow(
        title: String,
        subtitle: String,
        canNext: Boolean,
        onPrev: () -> Unit,
        onNext: () -> Unit,
        onPick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(8)
            }
        }
        val prevBtn = makeText("‹", 22f, "#FFFFFF", true).apply {
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_card_dark)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { onPrev() }
        }
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onPick() }
            addView(makeText(title, 15.5f, "#FFFFFF", true).apply { gravity = Gravity.CENTER })
            addView(makeText(subtitle, 11f, "#94A3B8", false).apply { gravity = Gravity.CENTER })
        }
        val nextBtn = makeText("›", 22f, if (canNext) "#FFFFFF" else "#475569", true).apply {
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_card_dark)
            alpha = if (canNext) 1f else 0.4f
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { if (canNext) onNext() }
        }
        row.addView(prevBtn)
        row.addView(center)
        row.addView(nextBtn)
        return row
    }

    private fun buildMetricCard(title: String, bigVal: String, sub: String, valColor: String): LinearLayout {
        return createCard(bottomMarginDp = 0).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(makeText(title, 12f, "#CBD5E1", true))
            addView(makeText(bigVal, 24f, valColor, true).apply {
                setPadding(0, dp(4), 0, if (sub.isNotEmpty()) dp(2) else 0)
            })
            if (sub.isNotEmpty()) {
                addView(makeText(sub, 11f, "#94A3B8", false))
            }
        }
    }

    private fun createCard(emerald: Boolean = false, bottomMarginDp: Int = 12): LinearLayout {
        return LinearLayout(this).apply {
            setBackgroundResource(if (emerald) R.drawable.bg_card_emerald else R.drawable.bg_card_dark)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(bottomMarginDp)
            }
        }
    }

    private fun buildMiniStat(label: String, value: String, colorHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(makeText(label, 11f, "#94A3B8", false).apply { gravity = Gravity.CENTER })
            addView(makeText(value, 16f, colorHex, true).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
            })
        }
    }

    private fun makeGradientBtn(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_button_cyan)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
            setOnClickListener { onClick() }
        }
    }

    private fun makeOutlineBtn(label: String, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38E8FF"))
            gravity = Gravity.CENTER
            background = makeRoundedBg("#1800D2FF", "#5538E8FF", 14)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42))
            setOnClickListener { onClick() }
        }
    }

    private fun makeChip(label: String, selected: Boolean, textColorHex: String? = null, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setTextColor(Color.parseColor(textColorHex ?: if (selected) "#050B18" else "#CBD5E1"))
            background = if (selected) ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_pill_selected)
            else makeRoundedBg("#331E3A5F", "#4438E8FF", 12)
            setOnClickListener { onClick() }
        }
    }

    private fun makeText(txt: String, sizeSp: Float, colorHex: String, bold: Boolean): TextView {
        return TextView(this).apply {
            text = txt
            textSize = sizeSp
            setTextColor(Color.parseColor(colorHex))
            if (bold) setTypeface(null, Typeface.BOLD)
        }
    }

    private fun makeRoundedBg(fillHex: String, strokeHex: String, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()
}
