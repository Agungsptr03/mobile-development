package com.asik.ai.auth

import android.os.Bundle
import android.util.Patterns
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.asik.ai.databinding.ActivityResetPasswordBinding
import com.google.firebase.auth.FirebaseAuth

class ResetPasswordActivity : AppCompatActivity() {

    private lateinit var binding: ActivityResetPasswordBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityResetPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBackLogin.setOnClickListener {
            finish()
        }

        binding.btnReset.setOnClickListener {
            val email = binding.edtEmailReset.text?.toString()?.trim().orEmpty()

            if (email.isEmpty()) {
                binding.edtEmailReset.error = "Email tidak boleh kosong"
                binding.edtEmailReset.requestFocus()
                return@setOnClickListener
            }

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                binding.edtEmailReset.error = "Format email tidak valid"
                binding.edtEmailReset.requestFocus()
                return@setOnClickListener
            }

            binding.btnReset.isEnabled = false
            FirebaseAuth.getInstance().sendPasswordResetEmail(email)
                .addOnCompleteListener { task ->
                    binding.btnReset.isEnabled = true
                    if (task.isSuccessful) {
                        Toast.makeText(
                            this,
                            "Email reset password telah dikirim ke $email",
                            Toast.LENGTH_LONG
                        ).show()
                        finish()
                    } else {
                        Toast.makeText(
                            this,
                            task.exception?.localizedMessage ?: "Gagal mengirim email reset",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
        }
    }
}