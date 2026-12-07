package com.pillerbean.slimefinder

/** 页面 -> Activity 的交互接口。 */
interface Host {
    fun startSearch()
    fun openPatternEditor()
    fun showResults()
    fun showSearch()
    fun showMap()
    fun showSettings()
    fun showFarmOnMap(index: Int)
    fun showPatternOnMap(index: Int)
    fun toast(message: String)
    fun openCacheManager()
}
