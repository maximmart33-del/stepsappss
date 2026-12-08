package com.bluesteps.pedometer

import android.content.Context
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInClient
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import java.time.LocalTime
import java.time.format.DateTimeFormatter

object CloudSyncManager {

    private var lastAutoSyncMs = 0L

    fun getWebClientId(context: Context): String? {
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return if (resId != 0) context.getString(resId) else null
    }

    fun isConfigured(context: Context): Boolean {
        val hasApp = runCatching {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)
        return hasApp && !getWebClientId(context).isNullOrBlank()
    }

    fun isSignedIn(context: Context): Boolean {
        if (!isConfigured(context)) return false
        return runCatching { FirebaseAuth.getInstance().currentUser != null }.getOrDefault(false)
    }

    fun getGoogleSignInClient(context: Context): GoogleSignInClient? {
        val webClientId = getWebClientId(context) ?: return null
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            .requestEmail()
            .build()
        return GoogleSignIn.getClient(context, gso)
    }

    fun signInWithIdToken(
        context: Context,
        idToken: String,
        db: StepDatabaseHelper,
        prefs: PrefsManager,
        onResult: (Boolean, String) -> Unit
    ) {
        if (!isConfigured(context)) {
            onResult(false, "Добавь google-services.json в папку app/")
            return
        }
        val auth = FirebaseAuth.getInstance()
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        auth.signInWithCredential(credential)
            .addOnSuccessListener { res ->
                val user = res.user
                if (user == null) {
                    onResult(false, "Не удалось получить профиль Google")
                    return@addOnSuccessListener
                }
                val prevUid = prefs.userUid
                if (prevUid.isNotEmpty() && prevUid != user.uid) {
                    db.clearAllRecords()
                }
                prefs.userUid = user.uid
                prefs.userEmail = user.email ?: ""
                prefs.userName = user.displayName ?: "Пользователь Google"
                syncNow(context, db, prefs, force = true) { ok, msg ->
                    onResult(true, if (ok) "Вход выполнен и данные синхронизированы" else msg)
                }
            }
            .addOnFailureListener { e ->
                onResult(false, e.localizedMessage ?: "Ошибка входа через Google")
            }
    }

    fun syncNow(
        context: Context,
        db: StepDatabaseHelper,
        prefs: PrefsManager,
        force: Boolean = false,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        if (!isSignedIn(context)) {
            onComplete?.invoke(false, "Не выполнен вход в аккаунт")
            return
        }
        val now = System.currentTimeMillis()
        if (!force && now - lastAutoSyncMs < 25_000L) {
            onComplete?.invoke(true, "Синхронизировано")
            return
        }
        lastAutoSyncMs = now

        val user = FirebaseAuth.getInstance().currentUser ?: return
        val docRef = FirebaseFirestore.getInstance().collection("users").document(user.uid)

        docRef.get()
            .addOnSuccessListener { snapshot ->
                val remoteDays = HashMap<String, Int>()
                var remoteGoal: Int? = null
                var remoteGoalUpdatedAt = 0L

                if (snapshot.exists()) {
                    val rawDays = snapshot.get("days") as? Map<*, *>
                    rawDays?.forEach { (k, v) ->
                        val key = k as? String
                        val steps = (v as? Number)?.toInt()
                        if (key != null && steps != null && steps > 0) {
                            remoteDays[key] = steps
                        }
                    }
                    remoteGoal = (snapshot.get("dailyGoal") as? Number)?.toInt()
                    remoteGoalUpdatedAt = (snapshot.get("goalUpdatedAt") as? Number)?.toLong() ?: 0L
                }

                // Объединяем облачные и локальные шаги (сохраняем максимум за каждый день)
                db.mergeRemoteRecords(remoteDays)

                if (remoteGoal != null && remoteGoal >= 100 && remoteGoalUpdatedAt > prefs.goalUpdatedAt) {
                    prefs.dailyGoal = remoteGoal
                    prefs.goalUpdatedAt = remoteGoalUpdatedAt
                }

                val mergedDays = db.getAllRecordsMap()
                val payload = hashMapOf(
                    "email" to (user.email ?: prefs.userEmail),
                    "name" to (user.displayName ?: prefs.userName),
                    "dailyGoal" to prefs.dailyGoal,
                    "goalUpdatedAt" to prefs.goalUpdatedAt,
                    "days" to mergedDays,
                    "updatedAt" to System.currentTimeMillis()
                )

                docRef.set(payload, SetOptions.merge())
                    .addOnSuccessListener {
                        val timeStr = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
                        prefs.lastSyncTime = "Сегодня в $timeStr"
                        StepCounterService.refreshNotification(context)
                        StepWidgetProvider.updateAllWidgets(context)
                        onComplete?.invoke(true, "Синхронизировано в $timeStr")
                    }
                    .addOnFailureListener { e ->
                        onComplete?.invoke(false, "Ошибка записи в облако: ${e.localizedMessage}")
                    }
            }
            .addOnFailureListener { e ->
                onComplete?.invoke(false, "Нет связи с облаком: ${e.localizedMessage}")
            }
    }

    fun signOut(
        context: Context,
        db: StepDatabaseHelper,
        prefs: PrefsManager,
        onDone: () -> Unit
    ) {
        syncNow(context, db, prefs, force = true) { _, _ ->
            runCatching { FirebaseAuth.getInstance().signOut() }
            val client = getGoogleSignInClient(context)
            val finish = {
                db.clearAllRecords()
                prefs.clearAccount()
                StepCounterService.refreshNotification(context)
                StepWidgetProvider.updateAllWidgets(context)
                onDone()
            }
            if (client != null) {
                client.signOut().addOnCompleteListener { finish() }
            } else {
                finish()
            }
        }
    }
}
