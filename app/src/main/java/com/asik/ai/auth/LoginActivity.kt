package com.asik.ai.auth

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.asik.ai.MainActivity
import com.asik.ai.data.local.SessionManager
import com.asik.ai.databinding.ActivityLoginBinding
import com.google.firebase.auth.FirebaseAuth

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private lateinit var auth: FirebaseAuth
    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        auth = FirebaseAuth.getInstance()
        sessionManager = SessionManager(this)

        // Auto-masuk jika sesi Firebase atau Mode Demo sudah aktif
        if (auth.currentUser != null || sessionManager.isDemoMode()) {
            openMainActivity()
            return
        }

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.forgotPassword.setOnClickListener {
            startActivity(Intent(this, ResetPasswordActivity::class.java))
        }

        binding.tvToRegister.setOnClickListener {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        binding.btnDemoMode.setOnClickListener {
            sessionManager.startDemoSession()
            Toast.makeText(this, "Mode Demo Lokal aktif", Toast.LENGTH_SHORT).show()
            openMainActivity()
        }

        binding.btnLogin.setOnClickListener {
            val email = binding.edtEmailLogin.text?.toString()?.trim().orEmpty()
            val password = binding.edtPasswordLogin.text?.toString().orEmpty()

            if (email.isEmpty()) {
                binding.edtEmailLogin.error = "Email harus diisi"
                binding.edtEmailLogin.requestFocus()
                return@setOnClickListener
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                binding.edtEmailLogin.error = "Format email tidak valid"
                binding.edtEmailLogin.requestFocus()
                return@setOnClickListener
            }

            if (password.isEmpty()) {
                binding.edtPasswordLogin.error = "Password harus diisi"
                binding.edtPasswordLogin.requestFocus()
                return@setOnClickListener
            }

            loginFirebase(email, password)
        }
    }

    private fun loginFirebase(email: String, password: String) {
        setLoading(true)
        auth.signInWithEmailAndPassword(email, password)
            .addOnCompleteListener(this) { task ->
                setLoading(false)
                if (task.isSuccessful) {
                    sessionManager.clearDemoSession()
                    val displayName = auth.currentUser?.displayName
                    if (!displayName.isNullOrBlank()) {
                        sessionManager.saveBusinessName(displayName)
                    }
                    Toast.makeText(this, "Selamat datang, $email", Toast.LENGTH_SHORT).show()
                    openMainActivity()
                } else {
                    val reason = task.exception?.localizedMessage ?: "Gagal masuk. Periksa koneksi atau gunakan Mode Demo."
                    Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun setLoading(isLoading: Boolean) {
        binding.progressLogin.visibility = if (isLoading) View.VISIBLE else View.GONE
        binding.btnLogin.isEnabled = !isLoading
        binding.btnDemoMode.isEnabled = !isLoading
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }
}