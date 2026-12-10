package eu.kanade.tachiyomi.ui.download

import android.annotation.SuppressLint
import android.view.View
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.ItemTouchHelper
import eu.davidea.flexibleadapter.FlexibleAdapter
import eu.davidea.viewholders.ExpandableViewHolder
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.databinding.DownloadHeaderBinding
import eu.kanade.tachiyomi.util.view.popupMenu

class DownloadHeaderHolder(view: View, adapter: FlexibleAdapter<*>) : ExpandableViewHolder(view, adapter) {

    private val binding = DownloadHeaderBinding.bind(view)

    init {
        ViewCompat.setAccessibilityHeading(binding.title, true)
    }

    @SuppressLint("SetTextI18n")
    fun bind(item: DownloadHeaderItem) {
        setDragHandleView(binding.reorder)
        binding.title.text = "${item.name} (${item.size})"
        binding.sourceMenu.setOnClickListener { view ->
            val current = (mAdapter.getItem(bindingAdapterPosition) as? DownloadHeaderItem) ?: return@setOnClickListener
            view.popupMenu(
                menuRes = R.menu.download_source_queue,
                initMenu = {
                    findItem(R.id.retry_source_downloads).isVisible =
                        current.subItems.any { it.download.status == Download.State.ERROR }
                },
                onMenuItemClick = {
                    (mAdapter as DownloadAdapter).downloadItemListener.onSourceMenuItem(current.id, this)
                },
            )
        }
    }

    override fun onActionStateChanged(position: Int, actionState: Int) {
        super.onActionStateChanged(position, actionState)
        if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
            binding.container.isDragged = true
            mAdapter.collapseAll()
        }
    }

    override fun onItemReleased(position: Int) {
        super.onItemReleased(position)
        binding.container.isDragged = false
        mAdapter.expandAll()
        (mAdapter as DownloadAdapter).downloadItemListener.onItemReleased(position)
    }
}
