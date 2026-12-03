package com.istd.smsforwarder.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.istd.smsforwarder.R
import androidx.core.content.ContextCompat
import com.istd.smsforwarder.data.AppDatabase
import com.istd.smsforwarder.data.AutoStatus
import com.istd.smsforwarder.data.SmsMessageEntity
import com.istd.smsforwarder.databinding.ActivityHistoryBinding
import com.istd.smsforwarder.databinding.ItemMessageBinding
import com.istd.smsforwarder.util.AppPrefs
import com.istd.smsforwarder.util.Formats
import com.istd.smsforwarder.util.ShareHelper
import kotlinx.coroutines.launch

class HistoryActivity : AppCompatActivity() {

    private lateinit var b: ActivityHistoryBinding
    private val dao by lazy { AppDatabase.get(this).smsDao() }

    private val adapter = MessageAdapter(
        onShare = { msg ->
            if (ShareHelper.share(this, msg.body, AppPrefs(this).openWhatsAppDirectly)) {
                lifecycleScope.launch { dao.markShared(msg.id, System.currentTimeMillis()) }
            }
        },
        onCopy = { msg -> ShareHelper.copy(this, msg.body) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityHistoryBinding.inflate(layoutInflater)
        setContentView(b.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        b.recycler.layoutManager = LinearLayoutManager(this)
        b.recycler.adapter = adapter

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                dao.observeLatest(AppDatabase.MAX_MESSAGES).collect { list ->
                    adapter.submitList(list)
                    b.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish(); return true
    }
}

class MessageAdapter(
    private val onShare: (SmsMessageEntity) -> Unit,
    private val onCopy: (SmsMessageEntity) -> Unit
) : ListAdapter<SmsMessageEntity, MessageAdapter.VH>(DIFF) {

    class VH(val b: ItemMessageBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemMessageBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        val ctx = holder.b.root.context
        holder.b.tvSender.text = item.sender
        holder.b.tvTime.text = Formats.dateTime(item.receivedAt)
        holder.b.tvBody.text = item.body
        val status = when {
            item.autoStatus == AutoStatus.SENT ->
                ctx.getString(R.string.hist_auto_sent, Formats.dateTime(item.autoSentAt ?: item.receivedAt))
            item.autoStatus == AutoStatus.FAILED ->
                ctx.getString(R.string.hist_auto_failed, Formats.dateTime(item.autoSentAt ?: item.receivedAt))
            item.autoStatus == AutoStatus.PENDING -> ctx.getString(R.string.hist_auto_pending)
            item.sharedAt != null -> ctx.getString(R.string.shared_at, Formats.dateTime(item.sharedAt))
            else -> null
        }
        holder.b.tvShared.visibility = if (status != null) View.VISIBLE else View.GONE
        holder.b.tvShared.text = status ?: ""
        holder.b.tvShared.setTextColor(
            ContextCompat.getColor(ctx, if (item.autoStatus == AutoStatus.FAILED) R.color.status_warn else R.color.status_on)
        )
        holder.b.btnShare.setOnClickListener { onShare(item) }
        holder.b.btnCopy.setOnClickListener { onCopy(item) }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<SmsMessageEntity>() {
            override fun areItemsTheSame(a: SmsMessageEntity, b: SmsMessageEntity) = a.id == b.id
            override fun areContentsTheSame(a: SmsMessageEntity, b: SmsMessageEntity) = a == b
        }
    }
}
