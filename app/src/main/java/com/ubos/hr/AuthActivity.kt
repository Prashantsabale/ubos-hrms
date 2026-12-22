package com.ubos.hr

import android.content.Intent
import android.os.Bundle
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.appcompat.app.AppCompatActivity
import com.ubos.hr.databinding.ActivityLoginBinding
import com.ubos.hr.domain.LoginThrottle
import com.ubos.hr.domain.PasswordHasher

class AuthActivity : AppCompatActivity() {
    private lateinit var binding: ActivityLoginBinding
    private var setupMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppContainer.init(this)

        val existing = AuthManager.current(this)
        AppContainer.prefs.sessionActive = existing != null
        if (existing != null) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        supportActionBar?.hide()

        setupMode = !AuthManager.hasCredential(this)
        binding.usernameInput.setText(AuthManager.SUPERUSER_USERNAME)
        binding.usernameInput.setSelection(binding.usernameInput.text?.length ?: 0)
        if (setupMode) {
            binding.confirmPasswordLayout.visibility = View.VISIBLE
            binding.loginButton.text = getString(R.string.setup_button)
            binding.loginHint.text = getString(R.string.setup_hint)
            binding.loginError.text = getString(R.string.password_policy)
        }

        binding.showPassword.setOnCheckedChangeListener { _, checked ->
            val method = if (checked) null else PasswordTransformationMethod.getInstance()
            binding.passwordInput.transformationMethod = method
            binding.confirmPasswordInput.transformationMethod = method
            binding.passwordInput.setSelection(binding.passwordInput.text?.length ?: 0)
            binding.confirmPasswordInput.setSelection(binding.confirmPasswordInput.text?.length ?: 0)
        }

        binding.passwordInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                submit(); true
            } else false
        }
        binding.loginButton.setOnClickListener { submit() }
    }

    private fun submit() {
        if (setupMode) createPassword() else signIn()
    }

    private fun createPassword() {
        val password = binding.passwordInput.text?.toString()?.toCharArray() ?: CharArray(0)
        val confirm = binding.confirmPasswordInput.text?.toString()?.toCharArray() ?: CharArray(0)
        val error = PasswordHasher.policyError(password, confirm)
        if (error != null) {
            binding.loginError.text = error
            return
        }
        AuthManager.setCredential(this, password, confirm)
        val session = AuthManager.authenticate(this, binding.usernameInput.text?.toString().orEmpty(), password)
        password.fill('\u0000')
        confirm.fill('\u0000')
        if (session == null) {
            binding.loginError.text = getString(R.string.login_failed)
            return
        }
        openMain(session)
    }

    private fun signIn() {
        val username = binding.usernameInput.text?.toString()?.trim().orEmpty()
        val password = binding.passwordInput.text?.toString()?.toCharArray() ?: CharArray(0)
        binding.loginError.text = ""
        if (username.isBlank() || password.isEmpty()) {
            binding.loginError.text = getString(R.string.login_required)
            return
        }
        val now = System.currentTimeMillis()
        val state = AuthManager.throttleState(this)
        if (LoginThrottle.isLocked(state, now)) {
            binding.loginError.text =
                getString(R.string.login_locked, LoginThrottle.remainingSeconds(state, now))
            return
        }
        val session = AuthManager.authenticate(this, username, password)
        password.fill('\u0000')
        binding.passwordInput.text?.clear()
        if (session == null) {
            val next = AuthManager.recordFailure(this)
            binding.loginError.text =
                if (LoginThrottle.isLocked(next, now))
                    getString(R.string.login_locked, LoginThrottle.remainingSeconds(next, now))
                else getString(R.string.login_attempts_left, LoginThrottle.attemptsLeft(next, now))
            return
        }
        AuthManager.recordSuccess(this)
        openMain(session)
    }

    private fun openMain(session: UserSession) {
        AuthManager.saveSession(this, session)
        AppContainer.prefs.sessionActive = true
        AppContainer.prefs.roleName = session.roleName
        AppContainer.prefs.actorName = session.displayName
        AppContainer.audit.log("LOGIN", "auth", session.username, "Signed in as ${session.roleName}")
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
