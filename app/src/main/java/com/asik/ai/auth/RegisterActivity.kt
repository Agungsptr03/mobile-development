package com.asik.ai.auth

import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.asik.ai.data.local.SessionManager
import com.asik.ai.databinding.ActivityRegisterBinding
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest

class RegisterActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRegisterBinding
    private lateinit var auth: FirebaseAuth
    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()
        sessionManager = SessionManager(this)

        binding.tvToLogin.setOnClickListener {
            finish()
        }

        binding.btnRegister.setOnClickListener {
            val businessName = binding.edtBusinessName.text?.toString()?.trim().orEmpty()
            val email = binding.edtEmailRegister.text?.toString()?.trim().orEmpty()
            val password = binding.edtPasswordRegister.text?.toString().orEmpty()

            if (businessName.isEmpty()) {
                binding.edtBusinessName.error = "Nama usaha harus diisi"
                binding.edtBusinessName.requestFocus()
                return@setOnClickListener
            }

            if (email.isEmpty()) {
                binding.edtEmailRegister.error = "Email harus diisi"
                binding.edtEmailRegister.requestFocus()
                return@setOnClickListener
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                binding.edtEmailRegister.error = "Format email tidak valid"
                binding.edtEmailRegister.requestFocus()
                return@setOnClickListener
            }

            if (password.isEmpty()) {
                binding.edtPasswordRegister.error = "Password harus diisi"
                binding.edtPasswordRegister.requestFocus()
                return@setOnClickListener
            }

            if (password.length < 6) {
                binding.edtPasswordRegister.error = "Password minimal 6 karakter"
                binding.edtPasswordRegister.requestFocus()
                return@setOnClickListener
            }

            registerFirebase(businessName, email, password)
        }
    }

    private fun registerFirebase(businessName: String, email: String, password: String) {
        binding.progressRegister.visibility = View.VISIBLE
        binding.btnRegister.isEnabled = false

        auth.createUserWithEmailAndPassword(email, password)
            .addOnCompleteListener(this) { task ->
                if (task.isSuccessful) {
                    val profileUpdate = UserProfileChangeRequest.Builder()
                        .setDisplayName(businessName)
                        .build()
                    auth.currentUser?.updateProfile(profileUpdate)?.addOnCompleteListener {
                        sessionManager.saveBusinessName(businessName)
                        auth.signOut()
                        binding.progressRegister.visibility = View.GONE
                        binding.btnRegister.isEnabled = true
                        Toast.makeText(this, "Registrasi berhasil, silakan masuk", Toast.LENGTH_SHORT).show()
                        finish()
                    } ?: run {
                        binding.progressRegister.visibility = View.GONE
                        binding.btnRegister.isEnabled = true
                        finish()
                    }
                } else {
                    binding.progressRegister.visibility = View.GONE
                    binding.btnRegister.isEnabled = true
                    Toast.makeText(
                        this,
                        task.exception?.localizedMessage ?: "Registrasi gagal",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
    }
}