package io.legado.app.base

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.AttributeSet
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.Window
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.viewbinding.ViewBinding
import io.legado.app.R
import io.legado.app.constant.AppConst
import io.legado.app.constant.Theme
import io.legado.app.help.config.AppConfig
import io.legado.app.lib.theme.Palette
import io.legado.app.lib.theme.ThemeStore
import io.legado.app.lib.theme.backgroundColor
import io.legado.app.lib.theme.primaryColor
import io.legado.app.ui.widget.TitleBar
import io.legado.app.utils.applyBackgroundTint
import io.legado.app.utils.applyOpenTint
import io.legado.app.utils.applyTint
import io.legado.app.utils.disableAutoFill
import io.legado.app.utils.fullScreen
import io.legado.app.utils.hideSoftInput
import io.legado.app.utils.isNightMode
import io.legado.app.utils.installMd3OverflowMenu
import io.legado.app.utils.setLightStatusBar
import io.legado.app.utils.setNavigationBarColorAuto
import io.legado.app.utils.setStatusBarColorAuto
import kotlinx.coroutines.launch

abstract class BaseActivity<VB : ViewBinding>(
    val fullScreen: Boolean = true,
    private val theme: Theme = Theme.Auto,
    private val toolBarTheme: Theme = Theme.Auto,
    private val transparent: Boolean = false,
    private val imageBg: Boolean = true,
    private val showOpenMenuIcon: Boolean = true
) : AppCompatActivity() {

    protected abstract val binding: VB

    val isInMultiWindow: Boolean
        @SuppressLint("ObsoleteSdkInt")
        get() {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                isInMultiWindowMode
            } else {
                false
            }
        }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppContextWrapper.wrap(newBase))
    }

    override fun onCreateView(
        parent: View?,
        name: String,
        context: Context,
        attrs: AttributeSet
    ): View? {
        if (AppConst.menuViewNames.contains(name) && parent?.parent is FrameLayout) {
            (parent.parent as View).setBackgroundColor(backgroundColor)
        }
        return super.onCreateView(parent, name, context, attrs)?.also { view ->
            if (view is Toolbar) view.installMd3OverflowMenu()
        }
    }

    @SuppressLint("ObsoleteSdkInt")
    override fun onCreate(savedInstanceState: Bundle?) {
        window.decorView.disableAutoFill()
        initTheme()
        super.onCreate(savedInstanceState)
        if (!shouldCreateContentView()) return
        setupSystemBar()
        setupPredictiveBack()
        setContentView(binding.root)
        upBackgroundImage()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            findViewById<TitleBar>(R.id.title_bar)
                ?.onMultiWindowModeChanged(isInMultiWindowMode, fullScreen)
        }
        observeLiveBus()
        onActivityCreated(savedInstanceState)
    }

    /**
     * 注册返回回调接管返回操作,系统不再播放预测性返回动画
     */
    private fun setupPredictiveBack() {
        if (!AppConfig.disablePredictiveBack
            || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
        ) {
            return
        }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(
            OnBackInvokedDispatcher.PRIORITY_DEFAULT,
            OnBackInvokedCallback { onBackPressedDispatcher.onBackPressed() }
        )
    }

    @RequiresApi(Build.VERSION_CODES.O)
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        findViewById<TitleBar>(R.id.title_bar)
            ?.onMultiWindowModeChanged(isInMultiWindowMode, fullScreen)
        setupSystemBar()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        findViewById<TitleBar>(R.id.title_bar)
            ?.onMultiWindowModeChanged(isInMultiWindow, fullScreen)
        setupSystemBar()
    }

    abstract fun onActivityCreated(savedInstanceState: Bundle?)

    protected open fun shouldCreateContentView(): Boolean = true

    protected open fun shouldShowWindowBackground(): Boolean = true

    final override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val bool = onCompatCreateOptionsMenu(menu)
        val titleBar: TitleBar? = findViewById<TitleBar>(R.id.title_bar)
            ?: findViewById(R.id.titleBar)
        menu.applyTint(
            this,
            toolBarTheme,
            transparentBar = titleBar?.usesTransparentForeground == true
        )
        titleBar?.applyForegroundColor()
        titleBar?.toolbar?.installActivityOverflowMenu()
        return bool
    }

    override fun onMenuOpened(featureId: Int, menu: Menu): Boolean {
        menu.applyOpenTint(this, showOpenMenuIcon)
        return super.onMenuOpened(featureId, menu)
    }

    open fun onCompatCreateOptionsMenu(menu: Menu) = super.onCreateOptionsMenu(menu)

    private fun Toolbar.installActivityOverflowMenu() {
        installMd3OverflowMenu(
            showIcons = showOpenMenuIcon,
            onPrepareMenu = { toolbarMenu -> onPrepareOptionsMenu(toolbarMenu) },
            onOpenCustomMenu = { toolbarMenu ->
                onMenuOpened(Window.FEATURE_OPTIONS_PANEL, toolbarMenu)
            },
            onShowCustomMenu = { anchor, toolbarMenu ->
                onShowActivityOverflowMenu(anchor, toolbarMenu)
            }
        )
    }

    /**
     * Gives an activity a chance to render its own overflow menu.
     *
     * Returning true means the shared popup has already been shown.
     */
    open fun onShowActivityOverflowMenu(anchor: View, menu: Menu): Boolean = false

    final override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            supportFinishAfterTransition()
            return true
        }
        return onCompatOptionsItemSelected(item)
    }

    open fun onCompatOptionsItemSelected(item: MenuItem) = super.onOptionsItemSelected(item)

    open fun initTheme() {
        when (theme) {
            Theme.Transparent -> setTheme(R.style.AppTheme_Transparent)
            Theme.Dark -> {
                setTheme(R.style.AppTheme_Dark)
                applyWindowBackground()
            }

            Theme.Light -> {
                setTheme(R.style.AppTheme_Light)
                applyWindowBackground()
            }

            else -> {
                // 用 uiMode 判断，而不是「主色够不够浅」。资源系统就是按 uiMode
                // 挑 values / values-night 的，两者一致才不会出现文字与底色反着来。
                if (resources.isNightMode) {
                    setTheme(R.style.AppTheme_Dark)
                } else {
                    setTheme(R.style.AppTheme_Light)
                }
                applyWindowBackground()
            }
        }
        applyPalette()
    }

    /**
     * 套上用户选的配色方案。
     * 必须在 super.onCreate() 之前做完：这一刻窗口还没建，
     * 之后 inflate 的每个视图读到的都是最终的主题属性，
     * 不会出现「先按默认灰画一帧、再跳成选中的色调」。
     */
    private fun applyPalette() {
        Palette.apply(this)
        if (theme != Theme.Transparent && shouldShowWindowBackground()) {
            window.decorView.applyBackgroundTint(backgroundColor)
        }
    }

    private fun applyWindowBackground() {
        if (shouldShowWindowBackground()) {
            window.decorView.applyBackgroundTint(backgroundColor)
        } else {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
    }

    /**
     * 窗口背景现在是纯色令牌（见 colors_study.xml 的 surface_page），不再支持自定义图片。
     * 保留这个钩子，欢迎页仍然会覆写它来放自定义启动图。
     */
    open fun upBackgroundImage() {
        if (!imageBg) return
        window.decorView.setBackgroundColor(backgroundColor)
    }

    open fun setupSystemBar() {
        if (fullScreen && !isInMultiWindow) {
            fullScreen()
        }
        val isTransparentStatusBar = AppConfig.isTransparentStatusBar
        val statusBarColor = ThemeStore.statusBarColor(this, isTransparentStatusBar)
        setStatusBarColorAuto(statusBarColor, isTransparentStatusBar, fullScreen)
        if (toolBarTheme == Theme.Dark) {
            setLightStatusBar(false)
        } else if (toolBarTheme == Theme.Light) {
            setLightStatusBar(true)
        }
        upNavigationBarColor()
    }

    /**
     * 导航栏与页面同色。
     *
     * 以前非沉浸模式下会把导航栏压暗一档，页面底与导航栏之间因此多出一条色带；
     * 现在底栏是一个悬浮胶囊，下面那层必须干净，否则胶囊看起来像是贴在一条
     * 深浅不一的边上。系统手势样式由 setNavigationBarColorAuto 负责。
     */
    open fun upNavigationBarColor() {
        setNavigationBarColorAuto(ThemeStore.navigationBarColor(this))
    }

    open fun observeLiveBus() {
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        return try {
            super.dispatchTouchEvent(ev)
        } catch (e: IllegalArgumentException) {
            e.printStackTrace()
            false
        }
    }

    override fun finish() {
        currentFocus?.hideSoftInput()
        super.finish()
    }
}
