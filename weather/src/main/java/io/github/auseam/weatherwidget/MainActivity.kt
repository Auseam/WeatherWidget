package io.github.auseam.weatherwidget

import android.Manifest
import android.provider.Settings
import android.widget.Switch
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ListView
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var store: ForecastStore
    private var enablingLocation = false
    private var syncingMetric = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != "background_opacity") showForecast()
    }
    private val refreshListener = { showForecast() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ForecastStore(this)
        setContentView(R.layout.activity_main)
        enablingLocation = savedInstanceState?.getBoolean("enabling_location") == true
        findViewById<Switch>(R.id.auto_location).setOnClickListener {
            if (store.autoLocate) {
                enablingLocation = false
                setLocationMode(false)
            } else {
                enablingLocation = true
                showForecast()
                if (TravelLocation.allowed(this)) setLocationMode(true)
                else explainLocation()
            }
        }
        findViewById<Button>(R.id.select_city).setOnClickListener { chooseCity() }
        findViewById<Button>(R.id.refresh).setOnClickListener { requestRefresh(force = true) }
        findViewById<Button>(R.id.pin).setOnClickListener { pinWidget() }
        findViewById<Button>(R.id.source).setOnClickListener {
            try {
                val station = store.selectedCity()?.let(store::cmaStation)
                val url = if (store.source == ForecastSource.CMA) {
                    if (station != null) "https://weather.cma.cn/web/weather/$station.html" else "https://weather.cma.cn/"
                } else "https://open-meteo.com/"
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.forecast_source, Toast.LENGTH_SHORT).show()
            }
        }

        val metric = findViewById<RadioGroup>(R.id.metric)
        metric.check(if (store.metric == Metric.RAIN) R.id.rain else R.id.temperature)
        metric.setOnCheckedChangeListener { _, id ->
            if (syncingMetric || id == View.NO_ID) return@setOnCheckedChangeListener
            store.metric = if (id == R.id.rain) Metric.RAIN else Metric.TEMPERATURE
            ForecastWidgetProvider.updateAll(this)
        }

        val sourceMode = findViewById<RadioGroup>(R.id.forecast_source_mode)
        sourceMode.check(when (store.source) {
            ForecastSource.XIAOMI -> R.id.follow_xiaomi
            ForecastSource.CMA -> R.id.use_cma
            ForecastSource.OPEN_METEO -> R.id.use_online
        })
        sourceMode.setOnCheckedChangeListener { _, id ->
            store.source = when (id) {
                R.id.follow_xiaomi -> ForecastSource.XIAOMI
                R.id.use_cma -> ForecastSource.CMA
                else -> ForecastSource.OPEN_METEO
            }
            val ids = AppWidgetManager.getInstance(this).getAppWidgetIds(ForecastWidgetProvider.component(this))
            if (ids.isNotEmpty()) ForecastRefreshWorker.schedule(this)
            ForecastWidgetProvider.updateAll(this)
            requestRefresh(force = false)
        }

        val opacity = findViewById<SeekBar>(R.id.opacity)
        opacity.progress = store.opacity
        setOpacityLabel(store.opacity)
        opacity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            private var tracking = false
            override fun onStartTrackingTouch(seekBar: SeekBar) { tracking = true }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                tracking = false
                ForecastWidgetProvider.updateAll(this@MainActivity)
            }
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                store.opacity = progress
                setOpacityLabel(progress)
                findViewById<ImageView>(R.id.widget_background)?.imageAlpha = widgetAlpha(progress)
                if (!tracking) ForecastWidgetProvider.updateAll(this@MainActivity)
            }
        })

        findViewById<RadioGroup>(R.id.tap_action).setOnCheckedChangeListener { _, id ->
            if (xiaomiWeatherIntent(this) != null) store.openXiaomi = id == R.id.open_xiaomi
        }
    }

    private fun setLocationMode(enabled: Boolean) {
        enablingLocation = false
        store.autoLocate = enabled
        if (AppWidgetManager.getInstance(this).getAppWidgetIds(ForecastWidgetProvider.component(this)).isNotEmpty()) {
            ForecastRefreshWorker.schedule(this)
        }
        ForecastWidgetProvider.updateAll(this)
        requestRefresh(force = true)
    }

    private fun permissionSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun backgroundPermission() {
        if (TravelLocation.allowed(this)) setLocationMode(true)
        else if (getPreferences(MODE_PRIVATE).getBoolean("asked_background", false)) permissionSettings()
        else {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_background", true).apply()
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 42)
        }
    }

    private fun explainLocation() {
        AlertDialog.Builder(this).setTitle(R.string.location_title).setMessage(R.string.location_explain)
            .setNegativeButton(android.R.string.cancel) { _, _ -> enablingLocation = false }
            .setOnCancelListener { enablingLocation = false }
            .setPositiveButton(R.string.location_settings) { _, _ ->
                if (TravelLocation.hasForeground(this)) backgroundPermission()
                else if (getPreferences(MODE_PRIVATE).getBoolean("asked_location", false) &&
                    !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)) permissionSettings()
                else {
                    getPreferences(MODE_PRIVATE).edit().putBoolean("asked_location", true).apply()
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 41)
                }
            }.show()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (!enablingLocation) return
        when (code) {
            41 -> if (TravelLocation.hasForeground(this)) backgroundPermission() else enablingLocation = false
            42 -> if (TravelLocation.allowed(this)) setLocationMode(true) else enablingLocation = false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("enabling_location", enablingLocation)
        super.onSaveInstanceState(outState)
    }

    override fun onStart() {
        super.onStart()
        store.register(preferenceListener)
        ManualForecastRefresh.listeners.add(refreshListener)
    }

    override fun onStop() {
        ManualForecastRefresh.listeners.remove(refreshListener)
        store.unregister(preferenceListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (enablingLocation && TravelLocation.allowed(this) && store.source == ForecastSource.CMA) setLocationMode(true)
        val xiaomiAvailable = xiaomiWeatherIntent(this) != null
        findViewById<View>(R.id.open_xiaomi).isEnabled = xiaomiAvailable
        findViewById<RadioGroup>(R.id.tap_action)
            .check(if (xiaomiAvailable && store.openXiaomi) R.id.open_xiaomi else R.id.open_forecast)
        showForecast()
        requestRefresh(force = false)
    }

    private fun setOpacityLabel(opacity: Int) {
        findViewById<TextView>(R.id.opacity_label).text = getString(R.string.background_opacity_value, opacity)
    }

    private fun requestRefresh(force: Boolean) {
        val request = store.request()
        if (request.followXiaomi || request.autoLocate || request.city != null) {
            ManualForecastRefresh.start(applicationContext, request, force)
        }
    }

    private fun showForecast() {
        val request = store.request()
        val city = request.city
        val snapshot = store.displaySnapshot()
        val xiaomiCity = snapshot?.xiaomiCity
        val cma = request.source == ForecastSource.CMA
        findViewById<Switch>(R.id.auto_location).apply {
            visibility = if (cma) View.VISIBLE else View.GONE
            isChecked = request.autoLocate
        }
        findViewById<View>(R.id.select_city).visibility = if (request.autoLocate) View.GONE else View.VISIBLE
        val supportsRain = !cma && xiaomiCity == null
        findViewById<Button>(R.id.source).setText(if (cma) R.string.cma_source_link else R.string.forecast_source)
        val refresh = ManualForecastRefresh.current?.takeIf { it.settings == request }
        val refreshing = refresh?.running == true
        val preview = findViewById<FrameLayout>(R.id.preview)
        preview.removeAllViews()
        val rendered = ForecastViews.create(this).apply(this, preview)
        if (snapshot == null) rendered.setOnClickListener {
            if (!request.autoLocate && city == null && (!request.followXiaomi || store.xiaomiStatus != null)) chooseCity()
            else requestRefresh(force = true)
        }
        preview.addView(rendered)
        findViewById<TextView>(R.id.selected_city).text = when {
            request.autoLocate && city == null -> getString(R.string.location_pending)
            request.followXiaomi && city != null -> getString(R.string.selected_backup_city, city.label)
            request.followXiaomi -> getString(R.string.backup_city)
            city != null -> getString(R.string.current_city, city.label)
            else -> getString(R.string.city)
        }
        findViewById<Button>(R.id.select_city).setText(
            if (request.followXiaomi) R.string.choose_backup_city else R.string.choose_city
        )
        findViewById<Button>(R.id.refresh).isEnabled = (city != null || request.followXiaomi || request.autoLocate) && !refreshing
        findViewById<View>(R.id.rain).isEnabled = supportsRain
        syncingMetric = true
        try {
            findViewById<RadioGroup>(R.id.metric).check(
                if (supportsRain && store.metric == Metric.RAIN) R.id.rain else R.id.temperature
            )
        } finally {
            syncingMetric = false
        }
        val status = findViewById<TextView>(R.id.forecast_status)
        status.text = buildList {
            if (refreshing) add(getString(R.string.fetching_forecast))
            if (snapshot != null) {
                val source = when {
                    cma -> R.string.cma_source_name
                    xiaomiCity != null -> R.string.xiaomi_source_name
                    else -> R.string.online_source_name
                }
                add(getString(R.string.forecast_updated, getString(source), UPDATE_TIME.format(snapshot.updated)))
            }
            if (cma) {
                if (request.autoLocate) {
                    if (!TravelLocation.allowed(this@MainActivity)) add(getString(R.string.location_revoked))
                    else if (store.locationProblem) add(getString(if (city == null) R.string.location_pending else R.string.location_missing))
                }
                val placed = AppWidgetManager.getInstance(this@MainActivity)
                    .getAppWidgetIds(ForecastWidgetProvider.component(this@MainActivity)).isNotEmpty()
                add(getString(if (placed) R.string.cma_schedule else R.string.cma_schedule_unplaced))
                if (!refreshing && store.cmaProblem) add(getString(if (placed) R.string.cma_problem else R.string.cma_problem_manual))
            } else if (xiaomiCity != null) {
                add(getString(R.string.xiaomi_city, xiaomiCity))
                if (!refreshing && store.xiaomiStatus == XiaomiStatus.EMPTY) add(getString(R.string.cached_forecast))
                if (store.metric == Metric.RAIN) add(getString(R.string.xiaomi_temperature_only))
            } else if (!refreshing) {
                if (request.followXiaomi) {
                    val problem = when (store.xiaomiStatus) {
                        XiaomiStatus.UNAVAILABLE -> R.string.xiaomi_data_unavailable
                        XiaomiStatus.DENIED -> R.string.xiaomi_data_denied
                        XiaomiStatus.EMPTY -> R.string.xiaomi_data_empty
                        null -> null
                    }
                    if (problem != null) add(getString(problem))
                }
                val onlineIssue = when (store.onlineProblem) {
                    OnlineProblem.NETWORK -> R.string.online_network_issue
                    OnlineProblem.RESPONSE -> R.string.online_response_issue
                    null -> null
                }
                if (onlineIssue != null) {
                    add(getString(onlineIssue))
                    if (snapshot != null) add(getString(R.string.cached_forecast))
                }
            }
        }.joinToString("\n")
        status.visibility = if (status.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun chooseCity() {
        val content = layoutInflater.inflate(R.layout.city_search, null)
        val query = content.findViewById<EditText>(R.id.city_query)
        val status = content.findViewById<TextView>(R.id.city_status)
        val results = content.findViewById<ListView>(R.id.city_results)
        val title = if (store.followXiaomi) R.string.choose_backup_city else R.string.choose_city
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.search, null).create()
        dialog.setOnShowListener {
            val search = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            fun runSearch() {
                val term = query.text.toString().trim()
                if (term.isBlank() || !search.isEnabled) return
                search.isEnabled = false
                query.isEnabled = false
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(query.windowToken, 0)
                results.visibility = View.GONE
                status.setText(R.string.searching)
                status.visibility = View.VISIBLE
                weatherNetwork.execute {
                    val response = runCatching { OpenMeteo.search(term) }
                    runOnUiThread {
                        if (!dialog.isShowing || isDestroyed) return@runOnUiThread
                        search.isEnabled = true
                        query.isEnabled = true
                        val cities = response.getOrNull().orEmpty()
                        if (cities.isEmpty()) {
                            status.setText(if (response.isFailure) R.string.city_error else R.string.no_cities)
                            return@runOnUiThread
                        }
                        status.visibility = View.GONE
                        results.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, cities.map(City::label))
                        results.visibility = View.VISIBLE
                        results.setOnItemClickListener { _, _, index, _ ->
                            val city = cities[index]
                            store.selectCity(city)
                            dialog.dismiss()
                            ForecastWidgetProvider.updateAll(this)
                            requestRefresh(force = true)
                        }
                    }
                }
            }
            search.setOnClickListener { runSearch() }
            query.setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    runSearch()
                    true
                } else false
            }
            query.requestFocus()
        }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
    }

    private fun pinWidget() {
        val manager = AppWidgetManager.getInstance(this)
        if (!manager.isRequestPinAppWidgetSupported ||
            !manager.requestPinAppWidget(ForecastWidgetProvider.component(this), null, null)) {
            Toast.makeText(this, R.string.pin_manually, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private val UPDATE_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.SIMPLIFIED_CHINESE)
            .withZone(ZoneId.systemDefault())
    }
}

private val weatherNetwork = Executors.newFixedThreadPool(2)

// Both the current request and its listeners are accessed on the main thread.
private object ManualForecastRefresh {
    class Request(val settings: ForecastRequest, val started: Instant = Instant.now()) {
        var running = true
    }

    var current: Request? = null
        private set
    val listeners = mutableSetOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun start(context: Context, settings: ForecastRequest, force: Boolean) {
        val previous = current
        if (previous?.settings == settings &&
            (previous.running || (!force && previous.started.isAfter(Instant.now().minusSeconds(30))))) return
        val request = Request(settings)
        current = request
        listeners.forEach { it() }
        weatherNetwork.execute {
            val result = runCatching { ForecastRepository.refresh(context, settings, force) }
            result.exceptionOrNull()?.let { Log.w("FourDayWeather", "Forecast refresh failed") }
            if (result.getOrNull() == true && settings.source == ForecastSource.CMA &&
                ForecastStore(context).request() == settings && AppWidgetManager.getInstance(context)
                    .getAppWidgetIds(ForecastWidgetProvider.component(context)).isNotEmpty()) {
                ForecastRefreshWorker.schedule(context)
            }
            main.post {
                ForecastWidgetProvider.updateAll(context)
                if (current === request) {
                    request.running = false
                    listeners.forEach { it() }
                }
            }
        }
    }
}
