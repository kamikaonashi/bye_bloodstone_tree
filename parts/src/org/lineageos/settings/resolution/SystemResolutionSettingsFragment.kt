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

package org.lineageos.settings.resolution

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import org.lineageos.settings.R

class SystemResolutionSettingsFragment : Fragment(), AdapterView.OnItemSelectedListener {
    private lateinit var resolutionUtils: ResolutionUtils
    private lateinit var summaryView: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.system_resolution_layout, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        resolutionUtils = ResolutionUtils(requireActivity())

        summaryView = view.findViewById(R.id.system_resolution_summary)
        val modeSpinner = view.findViewById<Spinner>(R.id.system_resolution_mode)

        modeSpinner.adapter = ArrayAdapter.createFromResource(
            requireActivity(),
            R.array.system_resolution_entries,
            android.R.layout.simple_spinner_dropdown_item
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        modeSpinner.onItemSelectedListener = this

        val current = resolutionUtils.globalState.takeIf { it in 0 until modeSpinner.adapter.count } ?: 0
        modeSpinner.setSelection(current, false)
        updateSummary(current)
    }

    override fun onResume() {
        super.onResume()
        requireActivity().setTitle(R.string.system_resolution_title)
    }

    private fun updateSummary(state: Int) {
        summaryView.text = getString(
            R.string.system_resolution_summary, resolutionUtils.getResolutionString(state)
        )
    }

    override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) {
        if (resolutionUtils.globalState != position) {
            resolutionUtils.globalState = position
            updateSummary(position)
        }
    }

    override fun onNothingSelected(parent: AdapterView<*>) {}
}
