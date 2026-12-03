package com.example.data.scheduler

class CommunityAgent {
    data class CommentReply(
        val commentId: String,
        val author: String,
        val originalComment: String,
        val replyUrdu: String,
        val isSpam: Boolean
    )

    fun processComment(commentId: String, author: String, text: String): CommentReply {
        val lower = text.lowercase()
        val isSpam = lower.contains("subscribe to my channel") || lower.contains("free money") || lower.contains("http")

        val reply = if (isSpam) {
            ""
        } else {
            "بہت شکریہ! آپ کے قیمتی تبصرے کا بہت شکریہ۔ مزید کہانیوں کے لیے جڑے رہیں۔"
        }

        return CommentReply(commentId, author, text, reply, isSpam)
    }
}
