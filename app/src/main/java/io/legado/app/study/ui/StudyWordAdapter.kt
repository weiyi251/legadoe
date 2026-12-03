package io.legado.app.study.ui

import android.content.Context
import android.view.ViewGroup
import io.legado.app.base.adapter.ItemViewHolder
import io.legado.app.base.adapter.RecyclerAdapter
import io.legado.app.databinding.ItemStudyWordBinding
import io.legado.app.study.data.StudyWord
import io.legado.app.study.help.StudyScheduler
import splitties.views.onClick
import splitties.views.onLongClick

class StudyWordAdapter(
    context: Context,
    private val callback: Callback,
) : RecyclerAdapter<StudyWord, ItemStudyWordBinding>(context) {

    override fun getViewBinding(parent: ViewGroup): ItemStudyWordBinding =
        ItemStudyWordBinding.inflate(inflater, parent, false)

    override fun convert(
        holder: ItemViewHolder,
        binding: ItemStudyWordBinding,
        item: StudyWord,
        payloads: MutableList<Any>
    ) {
        binding.tvWord.text = item.word
        binding.tvPhonetic.text = item.phonetic.takeIf { it.isNotEmpty() }?.let { "/${it}/" }.orEmpty()
        binding.tvTranslation.text = item.translationList.joinToString("；")
        binding.tvStage.text = if (item.state == StudyWord.STATE_MASTERED) {
            context.getString(io.legado.app.R.string.study_mastered)
        } else {
            StudyScheduler.stageLabel(item.reviewStage)
        }
    }

    override fun registerListener(holder: ItemViewHolder, binding: ItemStudyWordBinding) {
        binding.root.onClick {
            getItemByLayoutPosition(holder.layoutPosition)?.let { callback.onItemClick(it) }
        }
        binding.root.onLongClick {
            getItemByLayoutPosition(holder.layoutPosition)?.let { callback.onItemLongClick(it) }
            true
        }
    }

    interface Callback {
        fun onItemClick(item: StudyWord)
        fun onItemLongClick(item: StudyWord)
    }
}
