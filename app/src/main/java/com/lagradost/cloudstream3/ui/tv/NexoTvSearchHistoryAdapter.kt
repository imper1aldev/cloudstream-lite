package com.lagradost.cloudstream3.ui.tv

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.databinding.NexoTvSearchHistoryRowBinding
import com.lagradost.cloudstream3.ui.search.SearchHistoryItem

internal class NexoTvSearchHistoryAdapter(
    private val open: (SearchHistoryItem) -> Unit,
    private val remove: (SearchHistoryItem, Int) -> Unit,
    private val focused: (Int) -> Unit,
) : ListAdapter<SearchHistoryItem, NexoTvSearchHistoryAdapter.Row>(object : DiffUtil.ItemCallback<SearchHistoryItem>() {
    override fun areItemsTheSame(old: SearchHistoryItem, new: SearchHistoryItem) = old.key == new.key
    override fun areContentsTheSame(old: SearchHistoryItem, new: SearchHistoryItem) = old.searchText == new.searchText
}) {
    class Row(val binding: NexoTvSearchHistoryRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Row {
        val row = Row(NexoTvSearchHistoryRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        row.binding.apply {
            historyQuery.id = View.generateViewId()
            historyRemove.id = View.generateViewId()
            historyQuery.nextFocusRightId = historyRemove.id
            historyRemove.nextFocusLeftId = historyQuery.id
            historyQuery.setOnClickListener {
                val position = row.bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) open(getItem(position))
            }
            historyRemove.setOnClickListener {
                val position = row.bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) remove(getItem(position), position)
            }
            historyQuery.setOnFocusChangeListener { view, hasFocus -> if (hasFocus) focused(view.id) }
            historyRemove.setOnFocusChangeListener { view, hasFocus -> if (hasFocus) focused(view.id) }
        }
        return row
    }

    override fun onBindViewHolder(holder: Row, position: Int) {
        val item = getItem(position)
        holder.binding.apply {
            historyQuery.text = item.searchText
            historyQuery.tag = item.key
            historyRemove.contentDescription = root.context.getString(R.string.nexo_remove_search, item.searchText)
        }
    }
}
