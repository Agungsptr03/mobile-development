package com.asik.ai.fragments

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.asik.ai.ChangeEmailActivity
import com.asik.ai.R
import com.asik.ai.auth.LoginActivity
import com.asik.ai.data.local.SessionManager
import com.asik.ai.databinding.FragmentProfileBinding
import com.asik.ai.ui.components.MotionUtils
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.UserProfileChangeRequest

class ProfileFragment : Fragment() {

    private var _binding: FragmentProfileBinding? = null
    private val binding get() = _binding!!

    private lateinit var auth: FirebaseAuth
    private lateinit var sessionManager: SessionManager

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentProfileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        auth = FirebaseAuth.getInstance()
        sessionManager = SessionManager(requireContext())

        MotionUtils.attachSpringPress(binding.btnSaveName)
        MotionUtils.attachSpringPress(binding.btnSaveGeminiKey)
        MotionUtils.attachSpringPress(binding.btnSaveSerpapiKey)
        MotionUtils.attachSpringPress(binding.btnLogout)

        bindAccountSection()
        bindApiConfigSection()
        bindPasswordOverlayListeners()

        binding.btnSaveName.setOnClickListener { saveBusinessName() }
        binding.btnVerify.setOnClickListener { sendEmailVerification() }
        binding.btnChangePass.setOnClickListener {
            binding.edtCurrentPassword.text?.clear()
            binding.edtCurrentPassword.error = null
            MotionUtils.animatePopIn(binding.cvCurrentPass)
        }
        binding.btnChangeEmail.setOnClickListener {
            startActivity(Intent(requireContext(), ChangeEmailActivity::class.java))
        }
        binding.btnLogout.setOnClickListener { performLogout() }

        MotionUtils.animateStaggeredEntrance(
            listOf(binding.sectionIdentity, binding.sectionApiKeys, binding.btnLogout)
        )
    }

    private fun bindAccountSection() {
        binding.cviUser.setImageResource(R.drawable.umkm)
        val user = auth.currentUser

        if (user != null) {
            binding.tvAccountBadge.text = "Akun Firebase"
            binding.tvEmail.text = user.email ?: "-"
            binding.edtName.setText(sessionManager.getBusinessName(user.displayName ?: "Usaha UMKM"))
            binding.layoutFirebaseActions.visibility = View.VISIBLE
            binding.btnLogout.text = "Keluar Akun"

            if (user.isEmailVerified) {
                binding.iconVerify.visibility = View.VISIBLE
                binding.iconNotVerify.visibility = View.GONE
                binding.btnVerify.visibility = View.GONE
            } else {
                binding.iconVerify.visibility = View.GONE
                binding.iconNotVerify.visibility = View.VISIBLE
                binding.btnVerify.visibility = View.VISIBLE
            }
        } else {
            binding.tvAccountBadge.text = "Mode Demo Lokal"
            binding.tvEmail.text = SessionManager.DEMO_EMAIL
            binding.edtName.setText(sessionManager.getBusinessName())
            binding.iconVerify.visibility = View.GONE
            binding.iconNotVerify.visibility = View.GONE
            binding.layoutFirebaseActions.visibility = View.GONE
            binding.btnLogout.text = "Keluar Mode Demo / Login Akun"
        }
    }

    private fun bindApiConfigSection() {
        binding.edtGeminiKey.setText(sessionManager.getGeminiApiKey())
        binding.edtSerpapiKey.setText(sessionManager.getSerpApiKey())
        updateApiStatusLabels()

        binding.btnSaveGeminiKey.setOnClickListener {
            val key = binding.edtGeminiKey.text?.toString()?.trim().orEmpty()
            if (key.isEmpty()) {
                sessionManager.clearGeminiApiKey()
                Toast.makeText(requireContext(), "Kunci kosong, beralih ke mode offline lokal", Toast.LENGTH_SHORT).show()
            } else {
                sessionManager.saveGeminiApiKey(key)
                Toast.makeText(requireContext(), "Gemini API Key disimpan lokal", Toast.LENGTH_SHORT).show()
            }
            updateApiStatusLabels()
        }

        binding.btnClearGeminiKey.setOnClickListener {
            sessionManager.clearGeminiApiKey()
            binding.edtGeminiKey.text?.clear()
            updateApiStatusLabels()
            Toast.makeText(requireContext(), "Gemini Key dihapus", Toast.LENGTH_SHORT).show()
        }

        binding.btnSaveSerpapiKey.setOnClickListener {
            val key = binding.edtSerpapiKey.text?.toString()?.trim().orEmpty()
            if (key.isEmpty()) {
                sessionManager.clearSerpApiKey()
                Toast.makeText(requireContext(), "Kunci kosong, menggunakan Peta WebView + Impor Massal", Toast.LENGTH_SHORT).show()
            } else {
                sessionManager.saveSerpApiKey(key)
                Toast.makeText(requireContext(), "SerpApi Key disimpan lokal (multi-halaman aktif)", Toast.LENGTH_SHORT).show()
            }
            updateApiStatusLabels()
        }

        binding.btnClearSerpapiKey.setOnClickListener {
            sessionManager.clearSerpApiKey()
            binding.edtSerpapiKey.text?.clear()
            updateApiStatusLabels()
            Toast.makeText(requireContext(), "SerpApi Key dihapus", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateApiStatusLabels() {
        binding.tvAiModeStatus.text = if (sessionManager.hasGeminiApiKey()) {
            "Aktif: Hybrid (Gemini API + Fallback Lokal)"
        } else {
            "Aktif: Mesin Analisis Lokal (Offline, Gratis)"
        }

        binding.tvSerpapiModeStatus.text = if (sessionManager.hasSerpApiKey()) {
            "Aktif: SerpApi Multi-Halaman (hingga 60+ ulasan) + Peta Live"
        } else {
            "Aktif: Peta WebView Gratis + Smart Paste & Impor CSV"
        }
    }

    private fun saveBusinessName() {
        val newName = binding.edtName.text?.toString()?.trim().orEmpty()
        if (newName.isEmpty()) {
            binding.edtName.error = "Nama usaha tidak boleh kosong"
            binding.edtName.requestFocus()
            return
        }

        sessionManager.saveBusinessName(newName)
        val user = auth.currentUser
        if (user != null) {
            val request = UserProfileChangeRequest.Builder()
                .setDisplayName(newName)
                .build()
            user.updateProfile(request)
        }
        Toast.makeText(requireContext(), "Nama usaha diperbarui", Toast.LENGTH_SHORT).show()
    }

    private fun bindPasswordOverlayListeners() {
        binding.btnCancel.setOnClickListener { MotionUtils.animatePopOut(binding.cvCurrentPass) }
        binding.btnNewCancel.setOnClickListener {
            MotionUtils.animatePopOut(binding.cvCurrentPass)
            MotionUtils.animatePopOut(binding.cvUpdatePass)
        }

        binding.btnConfirm.setOnClickListener {
            val user = auth.currentUser ?: return@setOnClickListener
            val email = user.email ?: return@setOnClickListener
            val pass = binding.edtCurrentPassword.text?.toString().orEmpty()

            if (pass.isEmpty()) {
                binding.edtCurrentPassword.error = "Password saat ini wajib diisi"
                binding.edtCurrentPassword.requestFocus()
                return@setOnClickListener
            }

            binding.btnConfirm.isEnabled = false
            val credential = EmailAuthProvider.getCredential(email, pass)
            user.reauthenticate(credential).addOnCompleteListener { task ->
                if (_binding == null) return@addOnCompleteListener
                binding.btnConfirm.isEnabled = true
                when {
                    task.isSuccessful -> {
                        MotionUtils.animatePopOut(binding.cvCurrentPass)
                        binding.edtNewPass.text?.clear()
                        binding.edtConfirmPass.text?.clear()
                        MotionUtils.animatePopIn(binding.cvUpdatePass)
                    }
                    task.exception is FirebaseAuthInvalidCredentialsException -> {
                        binding.edtCurrentPassword.error = "Password salah"
                        binding.edtCurrentPassword.requestFocus()
                    }
                    else -> {
                        Toast.makeText(
                            requireContext(),
                            task.exception?.localizedMessage ?: "Verifikasi gagal",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

        binding.btnNewChange.setOnClickListener newPass@{
            val user = auth.currentUser ?: return@newPass
            val newPass = binding.edtNewPass.text?.toString().orEmpty()
            val confirmPass = binding.edtConfirmPass.text?.toString().orEmpty()

            if (newPass.isEmpty()) {
                binding.edtNewPass.error = "Password baru tidak boleh kosong"
                binding.edtNewPass.requestFocus()
                return@newPass
            }

            if (newPass.length < 6) {
                binding.edtNewPass.error = "Password minimal 6 karakter"
                binding.edtNewPass.requestFocus()
                return@newPass
            }

            if (confirmPass != newPass) {
                binding.edtConfirmPass.error = "Konfirmasi password tidak cocok"
                binding.edtConfirmPass.requestFocus()
                return@newPass
            }

            binding.btnNewChange.isEnabled = false
            user.updatePassword(newPass).addOnCompleteListener { task ->
                if (_binding == null) return@addOnCompleteListener
                binding.btnNewChange.isEnabled = true
                if (task.isSuccessful) {
                    MotionUtils.animatePopOut(binding.cvUpdatePass)
                    Toast.makeText(requireContext(), "Password diperbarui, silakan masuk ulang", Toast.LENGTH_SHORT).show()
                    performLogout()
                } else {
                    Toast.makeText(
                        requireContext(),
                        task.exception?.localizedMessage ?: "Gagal memperbarui password",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun sendEmailVerification() {
        val user = auth.currentUser ?: return
        user.sendEmailVerification().addOnCompleteListener { task ->
            if (_binding == null) return@addOnCompleteListener
            if (task.isSuccessful) {
                Toast.makeText(requireContext(), "Email verifikasi telah dikirim", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    requireContext(),
                    task.exception?.localizedMessage ?: "Gagal mengirim verifikasi",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun performLogout() {
        auth.signOut()
        sessionManager.clearDemoSession()
        val intent = Intent(requireContext(), LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        activity?.finish()
    }
}