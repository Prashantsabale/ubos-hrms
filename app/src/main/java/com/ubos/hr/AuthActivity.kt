package com.ubos.hr

import android.content.Intent
import android.os.Bundle
import android.text.method.PasswordTransformationMethod
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ubos.hr.databinding.ActivityLoginBinding

class AuthActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLoginBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppContainer.init(this)

        AuthManager.current(this)?.let {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.hide()

        binding.usernameInput.setText(AuthManager.SUPERUSER_USERNAME)
        binding.usernameInput.setSelection(binding.usernameInput.text?.length ?: 0)

        binding.showPassword.setOnCheckedChangeListener { _, checked ->
            binding.passwordInput.transformationMethod =
                if (checked) null else PasswordTransformationMethod.getInstance()
            binding.passwordInput.setSelection(binding.passwordInput.text?.length ?: 0)
        }

        binding.passwordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                attemptLogin()
                true
            } else false
        }
        binding.loginButton.setOnClickListener { attemptLogin() }
    }

    private fun attemptLogin() {
        val username = binding.usernameInput.text?.toString()?.trim().orEmpty()
        val password = binding.passwordInput.text?.toString().orEmpty()
        binding.loginError.text = ""
        if (username.isBlank() || password.isBlank()) {
            binding.loginError.text = getString(R.string.login_required)
            return
        }
        val session = AuthManager.authenticate(username, password)
        if (session == null) {
            binding.loginError.text = getString(R.string.login_failed)
            binding.passwordInput.text?.clear()
            Toast.makeText(this, getString(R.string.login_failed), Toast.LENGTH_SHORT).show()
            return
        }
        AuthManager.saveSession(this, session)
        AppContainer.prefs.roleName = session.roleName
        AppContainer.prefs.actorName = session.displayName
        AppContainer.audit.log("LOGIN", "auth", session.username,
            "Superuser signed in with full unrestricted access")
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
