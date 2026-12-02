package io.github.syedtahseen.geohook.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import io.github.syedtahseen.geohook.R
import io.github.syedtahseen.geohook.room.Favorite
import java.util.Locale

class FavListAdapter : ListAdapter<Favorite, FavListAdapter.ViewHolder>(FavDiffCallback()) {

    var onItemClick: ((Favorite) -> Unit)? = null
    var onItemDelete: ((Favorite) -> Unit)? = null
    var onItemEdit: ((Favorite) -> Unit)? = null
    var onItemMore: ((View, Favorite) -> Unit)? = null

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {

        private val coords: TextView = view.findViewById(R.id.coords)
        private val name: TextView = view.findViewById(R.id.name)
        private val more: ImageView = view.findViewById(R.id.more)
        private val namePill: View = view.findViewById(R.id.name_pill)

        fun bind(favorite: Favorite) {
            coords.text = String.format(Locale.US, "%.6f,%.6f", favorite.lat ?: 0.0, favorite.lng ?: 0.0)
            name.text = favorite.address
            coords.setOnClickListener { onItemClick?.invoke(favorite) }
            namePill.setOnClickListener { onItemEdit?.invoke(favorite) }
            more.setOnClickListener { onItemMore?.invoke(it, favorite) }
        }
    }

    class FavDiffCallback : DiffUtil.ItemCallback<Favorite>() {
        override fun areItemsTheSame(oldItem: Favorite, newItem: Favorite): Boolean {
            return oldItem.id == newItem.id
        }

        override fun areContentsTheSame(oldItem: Favorite, newItem: Favorite): Boolean {
            return oldItem == newItem
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.fav_items, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }
}
