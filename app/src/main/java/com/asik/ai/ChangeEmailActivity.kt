package com.asik.ai

import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.asik.ai.databinding.ActivityChangeEmailBinding
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException

class ChangeEmailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChangeEmailBinding
    private lateinit var auth: FirebaseAuth

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChangeEmailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        auth = FirebaseAuth.getInstance()
        val user = auth.currentUser
        if (user == null || user.email.isNullOrBlank()) {
            Toast.makeText(this, "Fitur ubah email hanya tersedia untuk akun Firebase", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        binding.cvChangeEmailInputPass.visibility = View.VISIBLE
        binding.cvChangeEmail.visibility = View.GONE

        binding.btnBackProfile.setOnClickListener {
            finish()
        }

        binding.btnNext.setOnClickListener {
            val pass = binding.edtChangeEmailPassword.text?.toString().orEmpty()
            if (pass.isEmpty()) {
                binding.edtChangeEmailPassword.error = "Password harus diisi"
                binding.edtChangeEmailPassword.requestFocus()
                return@setOnClickListener
            }

            binding.btnNext.isEnabled = false
            val credential = EmailAuthProvider.getCredential(user.email!!, pass)
            user.reauthenticate(credential).addOnCompleteListener { task ->
                binding.btnNext.isEnabled = true
                when {
                    task.isSuccessful -> {
                        binding.cvChangeEmailInputPass.visibility = View.GONE
                        binding.cvChangeEmail.visibility = View.VISIBLE
                    }
                    task.exception is FirebaseAuthInvalidCredentialsException -> {
                        binding.edtChangeEmailPassword.error = "Password salah"
                        binding.edtChangeEmailPassword.requestFocus()
                    }
                    else -> {
                        Toast.makeText(
                            this,
                            task.exception?.localizedMessage ?: "Verifikasi gagal",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }

        binding.btnChangeEmail.setOnClickListener newEmail@{
            val newEmail = binding.edtChangeEmail.text?.toString()?.trim().orEmpty()

            if (newEmail.isEmpty()) {
                binding.edtChangeEmail.error = "Email baru harus diisi"
                binding.edtChangeEmail.requestFocus()
                return@newEmail
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
                binding.edtChangeEmail.error = "Format email tidak valid"
                binding.edtChangeEmail.requestFocus()
                return@newEmail
            }

            binding.btnChangeEmail.isEnabled = false
            user.verifyBeforeUpdateEmail(newEmail).addOnCompleteListener { task ->
                binding.btnChangeEmail.isEnabled = true
                if (task.isSuccessful) {
                    Toast.makeText(
                        this,
                        "Tautan verifikasi perubahan email telah dikirim ke $newEmail",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                } else {
                    Toast.makeText(
                        this,
                        task.exception?.localizedMessage ?: "Gagal memproses perubahan email",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}