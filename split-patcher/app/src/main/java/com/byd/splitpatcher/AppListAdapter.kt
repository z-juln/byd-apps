package com.byd.splitpatcher

import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.File

data class InstalledAppItem(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val icon: Drawable?,
    val apkFiles: List<File>,
)

class AppListAdapter(
    private val onSelect: (InstalledAppItem) -> Unit,
) : RecyclerView.Adapter<AppListAdapter.VH>() {

    private var items: List<InstalledAppItem> = emptyList()
    private var selectedPackage: String? = null

    fun submitList(newItems: List<InstalledAppItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun setSelected(pkg: String?) {
        selectedPackage = pkg
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.ivIcon.setImageDrawable(item.icon)
        holder.tvAppName.text = item.appName
        holder.tvPackageName.text = "${item.packageName}  (v${item.versionName})"
        holder.tvBadge.text = if (item.apkFiles.size > 1) "多包(${item.apkFiles.size})" else "单包"

        val isSelected = item.packageName == selectedPackage
        holder.itemView.setBackgroundColor(
            if (isSelected) 0x333B82F6 else 0x00000000,
        )
        holder.itemView.setOnClickListener {
            selectedPackage = item.packageName
            notifyDataSetChanged()
            onSelect(item)
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(view: View) : RecyclerView.ViewHolder(view) {
        val ivIcon: ImageView = view.findViewById(R.id.ivIcon)
        val tvAppName: TextView = view.findViewById(R.id.tvAppName)
        val tvPackageName: TextView = view.findViewById(R.id.tvPackageName)
        val tvBadge: TextView = view.findViewById(R.id.tvBadge)
    }
}
