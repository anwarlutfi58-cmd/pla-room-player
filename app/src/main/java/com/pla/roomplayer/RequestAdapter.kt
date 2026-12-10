package com.pla.roomplayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Queue rows: one row = one complete TalkBack announcement. */
class RequestAdapter(
    private var items: List<RoomRequest>,
    private val onDelete: (RoomRequest) -> Unit
) : RecyclerView.Adapter<RequestAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val text: TextView = view.findViewById(R.id.requestText)
        val delete: Button = view.findViewById(R.id.btnDeleteRequest)
    }

    fun submit(newItems: List<RoomRequest>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun currentItems(): List<RoomRequest> = items

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_request, parent, false)
        return Holder(view)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val req = items[position]
        val songPart = req.song?.let { "${it.title} — ${it.channel}" } ?: req.query
        holder.text.text = "${req.username}: $songPart (${req.status.label})"
        holder.itemView.contentDescription = req.announcement()
        holder.delete.contentDescription = "Hapus request ${req.query} dari ${req.username}"
        holder.delete.setOnClickListener { onDelete(req) }
    }
}
