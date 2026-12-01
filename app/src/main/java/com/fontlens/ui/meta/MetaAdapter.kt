package com.fontlens.ui.meta

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.fontlens.R
import com.fontlens.databinding.ItemMetaRowBinding

/** Localised label for a [com.fontlens.data.META_FIELDS] key. */
fun metaLabel(ctx: Context, key: String): String = ctx.getString(when (key) {
    "family" -> R.string.meta_family
    "subfamily" -> R.string.meta_subfamily
    "fullName" -> R.string.meta_full_name
    "version" -> R.string.meta_version
    "postscript" -> R.string.meta_postscript
    "manufacturer" -> R.string.meta_manufacturer
    "designer" -> R.string.meta_designer
    "description" -> R.string.meta_description
    "trademark" -> R.string.meta_trademark
    "license" -> R.string.meta_license
    "licenseURL" -> R.string.meta_license_url
    "vendorURL" -> R.string.meta_vendor_url
    "designerURL" -> R.string.meta_designer_url
    "sampleText" -> R.string.meta_sample_text
    else -> R.string.meta_unknown
})

class MetaAdapter(private val items: List<Pair<String, String>>) : RecyclerView.Adapter<MetaAdapter.VH>() {

    class VH(val binding: ItemMetaRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemMetaRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.binding.tvKey.text = items[position].first
        holder.binding.tvValue.text = items[position].second
    }

    override fun getItemCount() = items.size
}
