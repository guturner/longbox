package com.guturner.longbox.server.collecting.clients.comicvine

/** Real ComicVine answers, trimmed of image sizes Longbox doesn't use (FEAT-45, captured Dec 2026). */
object ComicVineSamples {
    /** `issue/4000-1137136/`: DC K.O. #1. Its deck is null and its description HTML. */
    const val ISSUE =
        """{"error":"OK","limit":1,"offset":0,"number_of_page_results":1,"number_of_total_results":1,"status_code":1,"results":{"deck":null,""" +
            """"description":"<p><em>DC'S MAJOR 2025 EVENT IS HERE!<\/em><\/p><p><em>The Justice League’s only chance to defeat Darkseid is to """ +
            """enter a deadly tournament.<\/em><\/p><p><em>You want to get nuts? Let’s get nuts!<\/em><\/p>","id":1137136,""" +
            """"image":{"medium_url":"https:\/\/comicvine.gamespot.com\/a\/uploads\/scale_medium\/11161\/111615891\/9887483-cover.jpg"},""" +
            """"issue_number":"1","name":"Chapter One: Into the Ring","site_detail_url":"https:\/\/comicvine.gamespot.com\/dc-ko-1\/4000-1137136\/",""" +
            """"story_arc_credits":[{"api_detail_url":"https:\/\/comicvine.gamespot.com\/api\/story_arc\/4045-61292\/","id":61292,""" +
            """"name":"\"Justice League\" DC K.O.","site_detail_url":"https:\/\/comicvine.gamespot.com\/justice-league-dc-ko\/4045-61292\/"}],""" +
            """"character_credits":[{"api_detail_url":"https:\/\/comicvine.gamespot.com\/api\/character\/4005-1807\/","id":1807,""" +
            """"name":"Superman","site_detail_url":"https:\/\/comicvine.gamespot.com\/superman\/4005-1807\/"},""" +
            """{"api_detail_url":"https:\/\/comicvine.gamespot.com\/api\/character\/4005-1699\/","id":1699,"name":"Batman",""" +
            """"site_detail_url":"https:\/\/comicvine.gamespot.com\/batman\/4005-1699\/"},{"id":1,"name":" "}],""" +
            """"volume":{"id":167495,"name":"DC K.O."}},"version":"1.0"}"""

    /** `story_arc/4045-61292/`: a one-line deck, and a description that's a reading order. */
    const val STORY_ARC =
        """{"error":"OK","limit":1,"offset":0,"number_of_page_results":1,"number_of_total_results":1,"status_code":1,"results":{""" +
            """"deck":"DC greatest Heroes and Villains fight in a cosmic tournament to save the universe from Darkseid """ +
            """and crown a new King Omega. ",""" +
            """"description":"<h3>Prologue<\/h3><ol><li><a href=\"\/dc-all-in-special-1-alpha-omega\/4000-1072173\/\">""" +
            """DC All In Special #1<\/a><\/li><\/ol>",""" +
            """"id":61292,"image":{"medium_url":"https:\/\/comicvine.gamespot.com\/a\/uploads\/scale_medium\/9900116-large.jpg",""" +
            """"super_url":"https:\/\/comicvine.gamespot.com\/a\/uploads\/scale_large\/9900116-large.jpg"},""" +
            """"name":"\"Justice League\" DC K.O."},"version":"1.0"}"""

    /** Any request with a key ComicVine doesn't know. */
    const val BAD_KEY =
        """{"error":"Invalid API Key","limit":0,"offset":0,"number_of_page_results":0,"number_of_total_results":0,"status_code":100,"results":[]}"""

    const val NOT_FOUND = """{"error":"Object Not Found","status_code":101,"results":[]}"""

    const val RATE_LIMITED = """{"error":"Rate limit exceeded.  Slow down cowboy.","status_code":107,"results":[]}"""

    /** `story_arcs/?filter=name:owls`, as ComicVine answered it, plus a nameless arc to skip. */
    const val SEARCH =
        """{"error":"OK","limit":20,"offset":0,"number_of_page_results":3,"number_of_total_results":3,"status_code":1,"results":[""" +
            """{"id":56675,"name":"\"Batman\" The Night of the Owls"},{"id":56683,"name":"\"Batman\" A Court of Owls"},{"id":1,"name":""}],""" +
            """"version":"1.0"}"""

    /** What ComicVine's firewall answered for a URL it didn't like. */
    const val BLOCK_PAGE = """<!DOCTYPE html><html><body><h1>Malicious Request</h1><p>Something about your last request looks malicious.</p></body></html>"""
}
