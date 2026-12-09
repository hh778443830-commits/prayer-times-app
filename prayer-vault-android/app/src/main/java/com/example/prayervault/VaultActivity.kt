package com.example.prayervault

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.prayervault.databinding.ActivityVaultBinding
import com.example.prayervault.databinding.ItemShortcutBinding

class VaultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityVaultBinding
    private lateinit var adapter: ShortcutAdapter
    private val items = mutableListOf<ShortcutItem>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVaultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { onBackPressedDispatcher.onBackPressed() }
        binding.btnAdd.setOnClickListener { showAddDialog() }
        binding.btnOpenExternal.setOnClickListener {
            val url = binding.webView.url
            if (!url.isNullOrBlank()) openInBrowser(url)
        }

        setupWebView()
        loadShortcuts()

        adapter = ShortcutAdapter(
            items = items,
            onOpenWeb = { openInWebView(it) },
            onOpenApp = { openInstalledApp(it) },
            onOpenBrowser = { openInBrowser(it.url) },
            onDelete = { confirmDelete(it) }
        )
        binding.recyclerShortcuts.layoutManager = LinearLayoutManager(this)
        binding.recyclerShortcuts.adapter = adapter

        // Open first item by default in webview
        items.firstOrNull()?.let { openInWebView(it) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val webView = binding.webView
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.loadsImagesAutomatically = true
        webView.settings.useWideViewPort = true
        webView.settings.loadWithOverviewMode = true
        webView.settings.setSupportMultipleWindows(false)
        webView.settings.mediaPlaybackRequiresUserGesture = true
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return false
                val scheme = uri.scheme ?: return false
                if (scheme == "http" || scheme == "https") return false
                // Handle intents like whatsapp://, tg://, mailto: etc by trying to open externally
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    true
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                binding.progressBar.visibility = View.GONE
                binding.textCurrentUrl.text = url ?: ""
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                binding.progressBar.visibility = View.VISIBLE
                binding.textCurrentUrl.text = url ?: ""
            }
        }
    }

    private fun loadShortcuts() {
        items.clear()
        items.addAll(Prefs.getShortcuts(this))
    }

    private fun saveShortcuts() {
        Prefs.saveShortcuts(this, items)
    }

    private fun openInWebView(item: ShortcutItem) {
        binding.textCurrentTitle.text = item.name
        binding.textCurrentUrl.text = item.url
        binding.webView.visibility = View.VISIBLE
        binding.emptyState.visibility = View.GONE
        binding.webView.loadUrl(item.url)
    }

    private fun openInBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "تعذر فتح الرابط", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openInstalledApp(item: ShortcutItem) {
        val pkg = item.packageName.trim()
        if (pkg.isEmpty()) {
            Toast.makeText(this, "لا يوجد اسم حزمة محفوظ لهذا الاختصار. استخدم فتح المتصفح.", Toast.LENGTH_LONG).show()
            return
        }
        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            // Fallback: try market or browser
            Toast.makeText(this, "التطبيق غير مثبت على الجهاز. سيتم فتح الرابط.", Toast.LENGTH_SHORT).show()
            openInBrowser(item.url)
        }
    }

    private fun showAddDialog() {
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_add_shortcut, null)
        val nameInput = view.findViewById<EditText>(R.id.editShortcutName)
        val urlInput = view.findViewById<EditText>(R.id.editShortcutUrl)
        val pkgInput = view.findViewById<EditText>(R.id.editShortcutPackage)

        AlertDialog.Builder(this)
            .setTitle("إضافة اختصار")
            .setView(view)
            .setPositiveButton("إضافة") { _, _ ->
                val name = nameInput.text.toString().trim()
                var url = urlInput.text.toString().trim()
                val pkg = pkgInput.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) {
                    Toast.makeText(this, "أدخل الاسم والرابط", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    url = "https://$url"
                }
                val item = ShortcutItem(
                    id = System.currentTimeMillis().toString(),
                    name = name,
                    url = url,
                    packageName = pkg
                )
                items.add(item)
                saveShortcuts()
                adapter.notifyItemInserted(items.size - 1)
                openInWebView(item)
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun confirmDelete(item: ShortcutItem) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.delete))
            .setMessage(getString(R.string.shortcut_delete_confirm))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                val idx = items.indexOfFirst { it.id == item.id }
                if (idx >= 0) {
                    items.removeAt(idx)
                    saveShortcuts()
                    adapter.notifyItemRemoved(idx)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (binding.webView.canGoBack()) {
            binding.webView.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

class ShortcutAdapter(
    private val items: List<ShortcutItem>,
    private val onOpenWeb: (ShortcutItem) -> Unit,
    private val onOpenApp: (ShortcutItem) -> Unit,
    private val onOpenBrowser: (ShortcutItem) -> Unit,
    private val onDelete: (ShortcutItem) -> Unit
) : RecyclerView.Adapter<ShortcutAdapter.VH>() {

    class VH(val b: ItemShortcutBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): VH {
        val b = ItemShortcutBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(b)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.b.shortcutName.text = item.name
        holder.b.shortcutUrl.text = item.url
        holder.b.shortcutIcon.text = item.name.trim().firstOrNull()?.uppercase() ?: "?"
        holder.b.btnOpenWeb.setOnClickListener { onOpenWeb(item) }
        holder.b.btnOpenApp.setOnClickListener { onOpenApp(item) }
        holder.b.btnOpenBrowser.setOnClickListener { onOpenBrowser(item) }
        holder.b.btnDelete.setOnClickListener { onDelete(item) }
        holder.b.root.setOnClickListener { onOpenWeb(item) }
    }
}
