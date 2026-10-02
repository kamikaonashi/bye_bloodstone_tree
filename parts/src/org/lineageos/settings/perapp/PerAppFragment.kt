/*
 * Copyright (C) 2025 KamiKaonashi
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.perapp

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.settingslib.applications.ApplicationsState
import com.android.settingslib.applications.ApplicationsState.AppEntry

/**
 * A list of all launchable apps, each with a spinner to pick one of a few states.
 * Subclasses provide the states and where the selection is stored.
 */
abstract class PerAppFragment : Fragment(), ApplicationsState.Callbacks {
    protected abstract val layoutRes: Int
    protected abstract val listItemRes: Int
    protected abstract val recyclerViewId: Int
    protected abstract val titleRes: Int

    /** String resources of the selectable states, indexed by state. */
    protected abstract val stateLabels: IntArray

    protected abstract fun stateIcon(state: Int): Int
    protected abstract fun getState(packageName: String): Int
    protected abstract fun setState(packageName: String, state: Int)

    private lateinit var applicationsState: ApplicationsState
    private lateinit var session: ApplicationsState.Session
    private lateinit var activityFilter: ActivityFilter
    private val adapter = AppAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applicationsState = ApplicationsState.getInstance(requireActivity().application)
        session = applicationsState.newSession(this).also { it.onResume() }
        activityFilter = ActivityFilter(requireActivity().packageManager)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(layoutRes, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<RecyclerView>(recyclerViewId).also {
            it.layoutManager = LinearLayoutManager(requireActivity())
            it.adapter = adapter
        }
    }

    override fun onResume() {
        super.onResume()
        requireActivity().setTitle(titleRes)
        rebuild()
    }

    override fun onDestroy() {
        super.onDestroy()
        session.onPause()
        session.onDestroy()
    }

    override fun onPackageListChanged() {
        activityFilter.updateLauncherInfoList()
        rebuild()
    }

    override fun onRebuildComplete(entries: ArrayList<AppEntry>?) {
        if (entries != null) {
            adapter.setEntries(entries)
        }
    }

    override fun onLoadEntriesCompleted() {
        rebuild()
    }

    override fun onAllSizesComputed() {}
    override fun onLauncherInfoChanged() {}
    override fun onPackageIconChanged() {}
    override fun onPackageSizeChanged(packageName: String?) {}
    override fun onRunningStateChanged(running: Boolean) {}

    private fun rebuild() {
        session.rebuild(activityFilter, ApplicationsState.ALPHA_COMPARATOR)
    }

    private class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(org.lineageos.settings.R.id.app_name)
        val mode: Spinner = view.findViewById(org.lineageos.settings.R.id.app_mode)
        val icon: ImageView = view.findViewById(org.lineageos.settings.R.id.app_icon)
        val stateIcon: ImageView = view.findViewById(org.lineageos.settings.R.id.state)
    }

    private inner class ModeAdapter(context: Context) : BaseAdapter() {
        private val inflater = LayoutInflater.from(context)

        override fun getCount() = stateLabels.size

        override fun getItem(position: Int): Any = stateLabels[position]

        override fun getItemId(position: Int) = 0L

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = convertView as? TextView ?: inflater.inflate(
                android.R.layout.simple_spinner_dropdown_item, parent, false
            ) as TextView
            view.setText(stateLabels[position])
            view.textSize = 14f
            return view
        }
    }

    private inner class AppAdapter : RecyclerView.Adapter<ViewHolder>(),
        AdapterView.OnItemSelectedListener {

        private var entries: List<AppEntry> = emptyList()

        fun setEntries(newEntries: List<AppEntry>) {
            entries = newEntries
            notifyDataSetChanged()
        }

        override fun getItemCount() = entries.size

        override fun getItemId(position: Int) = entries[position].id

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
            LayoutInflater.from(parent.context).inflate(listItemRes, parent, false)
        )

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val entry = entries[position]
            holder.mode.adapter = ModeAdapter(holder.itemView.context)
            holder.mode.onItemSelectedListener = this
            holder.title.text = entry.label
            holder.title.setOnClickListener { holder.mode.performClick() }
            applicationsState.ensureIcon(entry)
            holder.icon.setImageDrawable(entry.icon)
            val state = getState(entry.info.packageName)
            holder.mode.setSelection(state, false)
            holder.mode.tag = entry
            holder.stateIcon.setImageResource(stateIcon(state))
        }

        override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
            val entry = parent.tag as AppEntry
            if (getState(entry.info.packageName) != position) {
                setState(entry.info.packageName, position)
                notifyDataSetChanged()
            }
        }

        override fun onNothingSelected(parent: AdapterView<*>) {}
    }

    /** Only shows apps that have a launcher activity. */
    private class ActivityFilter(private val packageManager: PackageManager) :
        ApplicationsState.AppFilter {

        private var launcherPackages = emptySet<String>()

        init {
            updateLauncherInfoList()
        }

        fun updateLauncherInfoList() {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            launcherPackages = packageManager.queryIntentActivities(intent, 0)
                .mapTo(HashSet()) { it.activityInfo.packageName }
        }

        override fun init() {}

        override fun filterApp(entry: AppEntry) = entry.info.packageName in launcherPackages
    }
}
