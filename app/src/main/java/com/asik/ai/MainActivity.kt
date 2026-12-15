package com.asik.ai

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.asik.ai.auth.LoginActivity
import com.asik.ai.data.local.SessionManager
import com.asik.ai.databinding.ActivityMainBinding
import com.asik.ai.fragments.ChatbotFragment
import com.asik.ai.fragments.FileFragment
import com.asik.ai.fragments.HomeFragment
import com.asik.ai.fragments.MapsSentimentFragment
import com.asik.ai.fragments.ProfileFragment
import com.google.firebase.auth.FirebaseAuth

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sessionManager: SessionManager
    private var activeTabId: Int = -1

    private data class DockSlot(
        val tabId: Int,
        val container: View,
        val icon: ImageView,
        val label: TextView
    )

    private lateinit var dockSlots: List<DockSlot>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        sessionManager = SessionManager(this)
        val isFirebaseSignedIn = FirebaseAuth.getInstance().currentUser != null
        if (!isFirebaseSignedIn && !sessionManager.isDemoMode()) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Sembunyikan floating dock otomatis saat keyboard terbuka agar mengetik tidak terhalang
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            binding.floatingDockCard.visibility = if (imeVisible) View.GONE else View.VISIBLE
            insets
        }

        dockSlots = listOf(
            DockSlot(TAB_HOME, binding.dockHome, binding.iconDockHome, binding.labelDockHome),
            DockSlot(TAB_FILE, binding.dockFile, binding.iconDockFile, binding.labelDockFile),
            DockSlot(TAB_MAPS, binding.dockMaps, binding.iconDockMaps, binding.labelDockMaps),
            DockSlot(TAB_CHATBOT, binding.dockChatbot, binding.iconDockChatbot, binding.labelDockChatbot),
            DockSlot(TAB_PROFILE, binding.dockProfile, binding.iconDockProfile, binding.labelDockProfile)
        )

        dockSlots.forEach { slot ->
            slot.container.setOnClickListener {
                selectTab(slot.tabId, animate = true)
            }
        }

        val initialTab = savedInstanceState?.getInt(KEY_ACTIVE_TAB, TAB_HOME) ?: TAB_HOME
        selectTab(initialTab, animate = false)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_ACTIVE_TAB, activeTabId)
    }

    fun navigateToTab(menuItemId: Int) {
        val mapped = when (menuItemId) {
            R.id.nav_home, TAB_HOME -> TAB_HOME
            R.id.nav_file, TAB_FILE -> TAB_FILE
            R.id.nav_maps, TAB_MAPS -> TAB_MAPS
            R.id.nav_chatbot, TAB_CHATBOT -> TAB_CHATBOT
            R.id.nav_profile, TAB_PROFILE -> TAB_PROFILE
            else -> TAB_HOME
        }
        selectTab(mapped, animate = true)
    }

    private fun selectTab(tabId: Int, animate: Boolean) {
        if (tabId == activeTabId) return
        activeTabId = tabId

        val activeIconColor = ContextCompat.getColor(this, R.color.brand_mint_glow)
        val activeTextColor = ContextCompat.getColor(this, R.color.white)
        val inactiveColor = ContextCompat.getColor(this, R.color.obsidian_muted)

        dockSlots.forEach { slot ->
            val isSelected = slot.tabId == tabId
            if (isSelected) {
                slot.container.setBackgroundResource(R.drawable.bg_dock_item_active)
                slot.icon.imageTintList = ColorStateList.valueOf(activeIconColor)
                slot.label.setTextColor(activeTextColor)
                if (animate) {
                    slot.icon.scaleX = 0.82f
                    slot.icon.scaleY = 0.82f
                    slot.icon.animate()
                        .scaleX(1.06f)
                        .scaleY(1.06f)
                        .setDuration(240L)
                        .setInterpolator(OvershootInterpolator(2.0f))
                        .withEndAction {
                            slot.icon.animate().scaleX(1f).scaleY(1f).setDuration(110L).start()
                        }
                        .start()
                }
            } else {
                slot.container.background = null
                slot.icon.imageTintList = ColorStateList.valueOf(inactiveColor)
                slot.label.setTextColor(inactiveColor)
            }
        }

        val targetFragment: Fragment = when (tabId) {
            TAB_HOME -> HomeFragment()
            TAB_FILE -> FileFragment()
            TAB_MAPS -> MapsSentimentFragment()
            TAB_CHATBOT -> ChatbotFragment()
            TAB_PROFILE -> ProfileFragment()
            else -> HomeFragment()
        }

        val tx = supportFragmentManager.beginTransaction()
        if (animate) {
            tx.setCustomAnimations(R.anim.frag_enter, R.anim.frag_exit)
        }
        tx.replace(R.id.fragment_container, targetFragment).commit()
    }

    companion object {
        private const val KEY_ACTIVE_TAB = "active_tab_id"
        const val TAB_HOME = 1
        const val TAB_FILE = 2
        const val TAB_MAPS = 3
        const val TAB_CHATBOT = 4
        const val TAB_PROFILE = 5
    }
}