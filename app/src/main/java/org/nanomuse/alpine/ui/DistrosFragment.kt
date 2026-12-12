package org.nanomuse.alpine.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import org.nanomuse.alpine.R
import org.nanomuse.alpine.distro.DistroManager
import org.nanomuse.alpine.distro.DistroSpec

class DistrosFragment : Fragment(R.layout.fragment_distros) {

    private lateinit var manager: DistroManager
    private lateinit var adapter: DistroAdapter

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        manager = DistroManager.get(requireContext())
        adapter = DistroAdapter(manager) { spec ->
            startActivity(DistroDetailActivity.intent(requireContext(), spec.id))
        }
        val list = view.findViewById<RecyclerView>(R.id.list)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        adapter.submit(manager.enabledDistros())
    }
}

class DistroAdapter(
    private val manager: DistroManager,
    private val onClick: (DistroSpec) -> Unit
) : RecyclerView.Adapter<DistroAdapter.Holder>() {

    private val items = ArrayList<DistroSpec>()

    fun submit(specs: List<DistroSpec>) {
        items.clear()
        items.addAll(specs)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_distro, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val spec = items[position]
        val context = holder.itemView.context
        holder.name.text = spec.name
        holder.description.text = spec.description
        holder.version.text = "نسخه " + UiKit.faNumbers(spec.version)
        holder.size.text = "دانلود " + UiKit.humanBytes(spec.rootfs.downloadBytes)
        val status = manager.status(spec.id)
        holder.state.text = UiKit.stateLabel(context, status.state)
        holder.badge.text = context.getString(R.string.distro_enabled_badge)
        holder.root.setOnClickListener { onClick(spec) }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val root: MaterialCardView = view.findViewById(R.id.root)
        val name: TextView = view.findViewById(R.id.tvName)
        val badge: TextView = view.findViewById(R.id.tvBadge)
        val description: TextView = view.findViewById(R.id.tvDescription)
        val version: TextView = view.findViewById(R.id.tvVersion)
        val size: TextView = view.findViewById(R.id.tvSize)
        val state: TextView = view.findViewById(R.id.tvState)
    }
}
