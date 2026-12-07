#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""build_wireframes.py — 生成 SlimeFinder 安卓版 UI 线框图（360x640 dp，3x 输出 1080x1920）。

依赖：Google Chrome（headless）。
用法：python build_wireframes.py [chrome_path]
输出：docs/ui/wire_*.png（对应 docs/ui/wire_*.html 源）
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = HERE

CSS = r"""
* { box-sizing: border-box; -webkit-font-smoothing: antialiased; }
html, body { margin: 0; padding: 0; }
body { width: 360px; height: 640px; overflow: hidden;
       font-family: "Microsoft YaHei", "PingFang SC", "Noto Sans CJK SC", sans-serif;
       background: #F6F8F3; color: #17251B; }
.screen { width: 360px; height: 640px; display: flex; flex-direction: column; background: #F6F8F3; position: relative; }
.status { height: 22px; flex: 0 0 22px; display: flex; align-items: center; justify-content: space-between; background: #1F4A32; color: #FFFFFF;
          padding: 0 10px; font-size: 9px; }
.appbar { height: 52px; flex: 0 0 52px; display: flex; align-items: center; justify-content: space-between;
          padding: 0 12px; background: #FFFFFF; border-bottom: 1px solid #DCE5DD; }
.appbar .title { font-size: 17px; font-weight: 700; }
.appbar .sub { font-size: 10px; color: #5F6F64; margin-left: 6px; font-weight: 400; }
.appbar .actions { display: flex; gap: 8px; font-size: 11px; color: #2F6B45; }
.iconbtn { width: 30px; height: 30px; display: flex; align-items: center; justify-content: center;
           border: 1px solid #DCE5DD; border-radius: 3px; font-size: 11px; color: #2F6B45; background: #fff; }
.content { flex: 1 1 auto; min-height: 0; padding: 10px 12px 8px; display: flex; flex-direction: column; gap: 8px; }
.content.scroll { overflow-y: auto; }
.footer { flex: 0 0 auto; padding: 8px 12px; background: #F6F8F3; border-top: 1px solid #DCE5DD; }
.card { background: #FFFFFF; border: 1px solid #DCE5DD; border-radius: 4px; padding: 10px 12px; }
.card-title { font-size: 12px; font-weight: 700; margin-bottom: 7px; display: flex; align-items: center; justify-content: space-between; }
.card-title .hint { font-size: 9.5px; color: #5F6F64; font-weight: 400; }
.row { display: flex; align-items: center; gap: 8px; }
.row + .row { margin-top: 7px; }
.label { font-size: 10.5px; color: #5F6F64; width: 62px; flex: 0 0 62px; }
.input { flex: 1 1 auto; height: 34px; border: 1px solid #CFDACF; border-radius: 3px; background: #FBFCFA;
         display: flex; align-items: center; padding: 0 9px; font-size: 12px; color: #17251B; }
.input .ph { color: #9AA89C; }
.input.small { flex: 0 0 78px; }
.input-unit { font-size: 9.5px; color: #5F6F64; }
.btn { height: 34px; padding: 0 12px; border: 1px solid #CFDACF; border-radius: 3px; background: #fff;
       font-size: 11px; color: #2F6B45; display: flex; align-items: center; justify-content: center; }
.btn.primary { background: #2F6B45; border-color: #2F6B45; color: #fff; height: 44px; font-size: 15px; font-weight: 700; }
.btn.ghost { background: #F1F5EE; }
.helper { font-size: 9.5px; color: #5F6F64; margin-top: 6px; }
.seg { display: flex; border: 1px solid #CFDACF; border-radius: 3px; overflow: hidden; height: 34px; flex: 0 0 auto; }
.seg .item { flex: 1 1 0; display: flex; align-items: center; justify-content: center; font-size: 11.5px; color: #2F6B45; background: #fff; }
.seg .item.on { background: #2F6B45; color: #fff; font-weight: 700; }
.chips { display: flex; gap: 6px; flex-wrap: wrap; }
.chip { height: 28px; padding: 0 10px; border: 1px solid #CFDACF; border-radius: 3px; display: flex;
        align-items: center; font-size: 10.5px; color: #2F6B45; background: #fff; }
.chip.on { background: #E8F1E9; border-color: #2F6B45; font-weight: 700; }
.switch { width: 34px; height: 20px; border-radius: 10px; background: #2F6B45; position: relative; flex: 0 0 34px; }
.switch::after { content: ""; position: absolute; width: 16px; height: 16px; border-radius: 50%; background: #fff; top: 2px; right: 2px; }
.switch.off { background: #C7D2C8; }
.switch.off::after { right: auto; left: 2px; }
.divider { height: 1px; background: #E7EEE7; margin: 4px 0; }
.spacer { flex: 1 1 auto; }
.bottombar { height: 52px; flex: 0 0 52px; background: #1F4A32; display: flex; }
.bottombar .tab { flex: 1 1 0; display: flex; flex-direction: column; align-items: center; justify-content: center;
                  gap: 2px; color: rgba(255,255,255,0.62); font-size: 9.5px; border-top: 3px solid transparent; }
.bottombar .tab.on { color: #FFFFFF; border-top-color: #8FCB9B; font-weight: 700; }
.bottombar .ico { font-size: 14px; line-height: 14px; }
.badge { font-size: 9px; padding: 1px 6px; border: 1px solid #CFDACF; border-radius: 2px; color: #5F6F64; }
.badge.green { border-color: #8FCB9B; color: #2F6B45; background: #E8F1E9; }
.mono { font-family: Consolas, "Courier New", monospace; }
.gridmini { display: grid; gap: 1px; background: #DCE5DD; width: 64px; height: 64px; grid-template-columns: repeat(4, 1fr); }
.gridmini div { background: #F7F9F5; }
.gridmini .g { background: #4C8F5F; }
.gridmini .w { background: #FFFFFF; }
.gridmini .ig { background: #C9D3C9; }
.cellgrid { display: grid; gap: 2px; background: #E3EAE2; padding: 2px; border: 1px solid #DCE5DD; }
.cellgrid div { background: #9AA89C; display: flex; align-items: center; justify-content: center; font-size: 8px; color: #fff; }
.cellgrid .g { background: #4C8F5F; }
.cellgrid .w { background: #FFFFFF; color: #9AA89C; }
.cellgrid .ig { background: #C9D3C9; }
.progress { height: 8px; border-radius: 2px; background: #E3EAE2; overflow: hidden; }
.progress > div { height: 100%; background: #4C8F5F; }
.statgrid { display: flex; gap: 8px; }
.stat { flex: 1 1 0; background: #F7F9F5; border: 1px solid #E3EAE2; border-radius: 3px; padding: 6px 8px; }
.stat .k { font-size: 9px; color: #5F6F64; }
.stat .v { font-size: 12px; font-weight: 700; margin-top: 2px; }
.list { display: flex; flex-direction: column; gap: 6px; }
.item { display: flex; align-items: center; gap: 8px; background: #fff; border: 1px solid #DCE5DD;
        border-radius: 3px; padding: 8px 10px; }
.item .idx { width: 22px; height: 22px; border-radius: 50%; background: #E8F1E9; color: #2F6B45;
             font-size: 10px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: 0 0 22px; }
.item .main { flex: 1 1 auto; }
.item .l1 { font-size: 11.5px; font-weight: 700; }
.item .l2 { font-size: 9.5px; color: #5F6F64; margin-top: 2px; }
.item .go { font-size: 10px; color: #2F6B45; border: 1px solid #CFDACF; padding: 3px 7px; border-radius: 2px; flex: 0 0 auto; }
.dim { position: absolute; inset: 0; background: rgba(12,24,16,0.45); }
.modal { position: absolute; left: 14px; right: 14px; top: 150px; background: #fff; border: 1px solid #DCE5DD; border-radius: 4px; padding: 14px; }
.map { position: relative; flex: 1 1 auto; min-height: 0; overflow: hidden; background: #E9EEE6; }
.mapcanvas { position: absolute; inset: 0; }
.mapcanvas i { position: absolute; display: block; }
.map .floatcard { position: absolute; left: 8px; right: 8px; background: #FFFFFF; border: 1px solid #DCE5DD;
                  border-radius: 4px; padding: 8px 10px; }
.marker { position: absolute; width: 20px; height: 20px; border-radius: 50%; background: #1F4A32; color: #fff;
          font-size: 10px; font-weight: 700; display: flex; align-items: center; justify-content: center;
          box-shadow: 0 0 0 2px #fff; }
.ring { position: absolute; border: 1.2px dashed #1F4A32; border-radius: 50%; opacity: 0.7; }
.legend { display: flex; gap: 10px; font-size: 9px; color: #33463A; align-items: center; flex-wrap: wrap; }
.legend i { display: inline-block; width: 8px; height: 8px; margin-right: 3px; border: 1px solid rgba(0,0,0,0.12); }
.toolbar { display: flex; gap: 6px; }
/* 用户要求：UI 不允许任何圆角，统一直角；地图 AFK 范围为数据几何，保留圆形 */
* { border-radius: 0 !important; }
.ring { border-radius: 50% !important; }
"""

STATUS = ("<div class=\"status\"><div>9:41</div>"
          "<div>4G ▮▮▮ 100%</div></div>")

NAV = ("<div class=\"bottombar\">"
       "<div class=\"tab {s}\"><div class=\"ico\">⌕</div><div>搜索</div></div>"
       "<div class=\"tab {m}\"><div class=\"ico\">⌖</div><div>地图</div></div>"
       "<div class=\"tab {g}\"><div class=\"ico\">≡</div><div>设置</div></div>"
       "</div>")


def nav(active):
    return NAV.format(s="on" if active == "s" else "",
                      m="on" if active == "m" else "",
                      g="on" if active == "g" else "")


def page(name, body, active_nav=None, extra_class=""):
    n = nav(active_nav) if active_nav else ""
    html = f"<div class=\"screen {extra_class}\">{STATUS}{body}{n}</div>"
    path = os.path.join(OUT, f"wire_{name}.html")
    with open(path, "w", encoding="utf-8") as f:
        f.write(f"<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>{CSS}</style></head><body>{html}</body></html>")
    return path


# ---------- 1. 启动校验 ----------
S1 = """
<div class="content" style="align-items:center;justify-content:center;gap:14px;">
  <div style="width:72px;height:72px;background:#4C8F5F;border-radius:12px 12px 6px 6px;position:relative;">
    <div style="position:absolute;left:16px;top:26px;width:12px;height:14px;background:#fff;border-radius:2px;"></div>
    <div style="position:absolute;left:44px;top:26px;width:12px;height:14px;background:#fff;border-radius:2px;"></div>
  </div>
  <div style="font-size:20px;font-weight:700;">史莱姆区块查找器</div>
  <div style="font-size:11px;color:#5F6F64;">基岩版 · 安卓版 · 非商业使用</div>
  <div class="card" style="width:100%;margin-top:10px;">
    <div class="card-title">校验内置缓存 <span class="hint">约 3–5 秒</span></div>
    <div class="progress"><div style="width:68%"></div></div>
    <div style="display:flex;justify-content:space-between;margin-top:6px;font-size:9.5px;color:#5F6F64;">
      <span>读取索引 / 抽样校验瓦片…</span><span class="mono">68%</span></div>
    <div class="helper">缓存范围：±65,536 区块 · 原始 2.0 GiB · 按瓦片动态解压读取，不复制到内部存储。</div>
  </div>
  <div style="font-size:9.5px;color:#8A9A8F;">首次启动仅校验，无需长时间计算</div>
</div>
"""

# ---------- 2. 搜索页（图案搜索） ----------
S2 = """
<div class="appbar"><div><span class="title">查找</span><span class="sub">基岩版</span></div>
  <div class="actions"><div class="iconbtn">?</div></div></div>
<div class="content scroll">
  <div class="card"><div class="card-title">世界种子 <span class="hint">64 位整数</span></div>
    <div class="row" style="margin-top:0"><div class="input"><span class="ph">输入基岩版世界种子</span></div><div class="btn">随机</div></div></div>
  <div class="card"><div class="row" style="margin-top:0"><div class="label">游戏版本</div>
      <div class="input">26.60-26.66（最新）<span style="margin-left:auto;">▾</span></div></div>
    <div class="helper">支持全部基岩版本（16 个版本组）；点按展开/收起折叠版本列表（按大版本分组）。</div></div>
  <div class="seg"><div class="item on">图案搜索</div><div class="item">单人农场</div></div>
  <div class="card"><div class="card-title">目标图案 <span class="hint">三色格</span></div>
    <div class="row" style="margin-top:0">
      <div class="gridmini"><div class="g"></div><div class="g"></div><div class="w"></div><div class="ig"></div>
        <div class="g"></div><div class="g"></div><div class="w"></div><div class="ig"></div>
        <div class="ig"></div><div class="ig"></div><div class="ig"></div><div class="ig"></div>
        <div class="ig"></div><div class="ig"></div><div class="ig"></div><div class="ig"></div></div>
      <div style="flex:1 1 auto">
        <div class="row" style="margin-top:0"><div class="label" style="width:52px;flex-basis:52px">目标数量</div><div class="input small">100</div></div>
        <div class="row"><div class="label" style="width:52px;flex-basis:52px">方向锁定</div><div class="switch"></div></div>
        <div class="btn" style="margin-top:7px;">编辑图案（2×2 全绿）</div>
      </div></div></div>
  <div class="card"><div class="card-title">搜索范围 <span class="hint">内置 ±65,536 区块</span></div>
    <div class="chips"><div class="chip">256</div><div class="chip on">1024</div><div class="chip">2048</div><div class="chip">4096</div><div class="chip">自定义</div></div>
    <div class="row" style="margin-top:8px"><div class="input small mono">-1024</div><span class="input-unit">~</span>
      <div class="input small mono">1024</div><span class="input-unit">半径（区块）</span></div></div>
</div>
<div class="footer"><div class="btn primary">开始搜索</div></div>
"""

# ---------- 3. 搜索页（单人农场） ----------
S3 = """
<div class="appbar"><div><span class="title">查找</span><span class="sub">基岩版</span></div>
  <div class="actions"><div class="iconbtn">?</div></div></div>
<div class="content scroll">
  <div class="card"><div class="card-title">世界种子 <span class="hint">64 位整数</span></div>
    <div class="row" style="margin-top:0"><div class="input mono">123456789</div><div class="btn">随机</div></div></div>
  <div class="card"><div class="row" style="margin-top:0"><div class="label">游戏版本</div>
      <div class="input">26.60-26.66（最新）<span style="margin-left:auto;">▾</span></div></div>
    <div class="helper">版本决定层数、三维群系、硫方怪与刷怪半径；点按展开折叠版本列表。</div></div>
  <div class="seg"><div class="item">图案搜索</div><div class="item on">单人农场</div></div>
  <div class="card"><div class="card-title">农场参数 <span class="hint">可调整 2 项</span></div>
    <div class="row" style="margin-top:0"><div class="label">目标数量</div><div class="input small mono">10</div><span class="input-unit">个（1–50）</span></div>
    <div class="row"><div class="label">模拟距离</div>
      <div class="chips" style="flex:1 1 auto"><div class="chip">4</div><div class="chip">6</div><div class="chip on">8</div><div class="chip">10</div><div class="chip">12</div></div></div>
    <div class="helper">模拟距离 4 → 刷怪球壳 24~44 格；≥6 → 24~128 格，另受区块模拟 mask 限制（曼哈顿 n-1）。</div>
    <div class="helper">农场层：Y=-64~36 共 26 层（每层 3 格空气、4 格层高）；旧版（&lt;1.18）为 Y=0~36 共 10 层。</div>
    <div class="row" style="margin-top:8px"><div class="label">输出示例</div><div class="input mono">平均效率 1234 · 挂机坐标 X/Y/Z</div></div>
    <div class="helper">其余参数固定（内环 24、最小间距 24、候选池 max(N,32)）；结果给出整个农场平均效率与算法枚举的绝对挂机坐标。</div></div>
  <div class="card"><div class="card-title">搜索范围</div>
    <div class="chips"><div class="chip">256</div><div class="chip on">1024</div><div class="chip">2048</div><div class="chip">自定义</div></div></div>
</div>
<div class="footer"><div class="btn primary">开始搜索</div></div>
"""

# ---------- 4. 图案编辑器 ----------
rows = [
    ["g", "g", "ig", "ig", "ig", "w", "ig"],
    ["g", "g", "ig", "ig", "ig", "w", "ig"],
    ["ig", "ig", "g", "ig", "ig", "ig", "ig"],
    ["ig", "ig", "ig", "w", "ig", "ig", "ig"],
    ["ig", "g", "ig", "ig", "ig", "ig", "ig"],
    ["ig", "ig", "ig", "ig", "g", "g", "ig"],
    ["ig", "ig", "ig", "ig", "g", "g", "ig"],
]
cells = "".join("".join(f'<div class="{c}">{"绿" if c == "g" else ("白" if c == "w" else "")}</div>' for c in r) for r in rows)
S4 = f"""
<div class="appbar"><div><span class="title">图案编辑</span></div>
  <div class="actions"><div class="btn" style="height:28px">重置</div></div></div>
<div class="content">
  <div class="card" style="padding:8px 12px;"><div class="row" style="margin-top:0">
    <div class="label">行 / 列</div><div class="input small mono">7</div><span class="input-unit">×</span>
    <div class="input small mono">7</div><div class="btn">应用</div></div></div>
  <div class="card" style="display:flex;justify-content:center;padding:12px;">
    <div class="cellgrid" style="grid-template-columns:repeat(7,26px);width:max-content;">{cells}</div></div>
  <div class="card" style="padding:8px 12px;"><div class="legend">
    <span><i style="background:#C9D3C9"></i>忽略</span>
    <span><i style="background:#FFFFFF"></i>非史莱姆</span>
    <span><i style="background:#4C8F5F"></i>史莱姆</span>
    <span style="margin-left:auto;color:#5F6F64;">点击循环切换</span></div></div>
</div>
<div class="footer"><div class="row" style="gap:8px;margin-top:0">
  <div class="btn" style="flex:1 1 0;height:44px">取消</div>
  <div class="btn primary" style="flex:2 1 0">保存图案</div></div></div>
"""

# ---------- 5. 搜索进度 ----------
S5 = """
<div class="appbar"><div><span class="title">查找</span></div><div class="actions"><div class="iconbtn">?</div></div></div>
<div class="content" style="opacity:0.32;">
  <div class="card"><div class="card-title">世界种子</div><div class="row" style="margin-top:0"><div class="input mono">123456789</div></div></div>
  <div class="seg"><div class="item on">图案搜索</div><div class="item">单人农场</div></div>
  <div class="card" style="height:64px"></div>
</div>
<div class="dim"></div>
<div class="modal">
  <div style="font-size:15px;font-weight:700;">正在搜索</div>
  <div style="font-size:10px;color:#5F6F64;margin-top:3px;">阶段 2/3 · 严格匹配图案</div>
  <div class="progress" style="margin-top:12px;height:10px;"><div style="width:42%"></div></div>
  <div style="display:flex;justify-content:space-between;margin-top:6px;font-size:10px;">
    <span class="mono">42%</span><span class="mono">预计剩余 3 秒</span></div>
  <div class="statgrid" style="margin-top:12px;">
    <div class="stat"><div class="k">已扫描</div><div class="v">12,288</div></div>
    <div class="stat"><div class="k">速度</div><div class="v">8.4M/s</div></div>
    <div class="stat"><div class="k">已找到</div><div class="v">7</div></div></div>
  <div class="row" style="margin-top:12px;"><div class="btn" style="flex:1 1 0;height:38px">取消搜索</div></div>
</div>
"""

# ---------- 6. 结果列表 ----------
items = "".join(f"""
<div class="item"><div class="idx">{i}</div>
  <div class="main"><div class="l1">农场平均效率 {1234-i*17} · 有效层 {22-i}/26 · 硫黄层 2</div>
    <div class="l2">挂机点 ({200+i*112}, {-21-i*4}, {-50-i*37}) · 农场中心 ({13+i*7}, {9+i*3}) · 模拟距离 8</div></div>
  <div class="go">地图</div></div>""" for i in range(1, 6))
S6 = f"""
<div class="appbar"><div><span class="title">搜索结果</span><span class="sub">单人农场</span></div>
  <div class="actions"></div></div>
<div class="content scroll">
  <div class="card" style="padding:8px 12px;"><div style="display:flex;align-items:center;justify-content:space-between;">
    <div style="font-size:11px;">共 <b>10</b> 个候选（目标数量 10）· 按平均效率排序</div>
    <div class="chips"><div class="chip on" style="height:24px">按效率</div><div class="chip" style="height:24px">按距离</div></div></div>
    <div class="helper">权重 = <b>整个农场的平均效率</b>（全部 26/10 层加权有效面积的平均值）；版本与模拟距离影响层数、群系与激活范围。</div></div>
  <div class="list">{items}</div>
  <div class="card" style="padding:8px 12px;"><div class="helper" style="margin-top:0">老版本提示：1.11.1–1.11.2、1.12–1.16.0 存在史莱姆不刷/异常问题；26.20 为实验版（无硫方怪）。</div></div>
</div>
<div class="footer"><div class="btn primary">在地图上查看</div></div>
"""

# ---------- 7. 地图预览 ----------
slimes = "".join(
    f'<i style="left:{x}px;top:{y}px;width:18px;height:18px;background:rgba(52,122,70,0.55);border:1px solid rgba(34,86,52,0.35);"></i>'
    for x, y in [(40, 40), (76, 40), (112, 58), (148, 76), (58, 94), (94, 112),
                 (166, 130), (202, 148), (22, 148), (238, 184), (274, 184),
                 (166, 220), (202, 238), (58, 256), (94, 274), (130, 292),
                 (238, 310), (274, 328), (166, 346), (202, 364), (58, 382)])
S7 = f"""
<div class="appbar"><div><span class="title">地图</span><span class="sub">种子 123456789 · 26.60-26.66</span></div>
  <div class="actions"><div class="iconbtn">?</div></div></div>
<div class="map">
  <div class="mapcanvas">
    <i class="plain" style="left:0;top:0;width:210px;height:170px;background:#B6CD8F;"></i>
    <i style="left:210px;top:0;width:150px;height:120px;background:#8FB27A;"></i>
    <i style="left:0;top:170px;width:120px;height:160px;background:#9BBCA5;"></i>
    <i style="left:120px;top:210px;width:120px;height:120px;background:#E4D9A6;"></i>
    <i style="left:240px;top:120px;width:120px;height:120px;background:#A9C2DA;"></i>
    <i style="left:240px;top:240px;width:120px;height:150px;background:#B6CD8F;"></i>
    <i style="left:60px;top:330px;width:180px;height:140px;background:#8FB27A;"></i>
    <i style="left:0;top:470px;width:180px;height:90px;background:#A9C2DA;"></i>
    {slimes}
    <i class="ring" style="left:180px;top:150px;width:150px;height:150px;"></i>
    <i class="marker" style="left:216px;top:194px;">1</i>
    <i class="marker" style="left:266px;top:152px;background:#3E7D52;">2</i>
    <i class="marker" style="left:194px;top:260px;background:#3E7D52;">3</i>
    <i style="left:170px;top:220px;width:16px;height:16px;border:1.5px solid #17251B;border-radius:50%;background:transparent;"></i>
    <i style="left:178px;top:188px;width:1px;height:14px;background:#17251B;"></i>
    <i style="left:178px;top:234px;width:1px;height:14px;background:#17251B;"></i>
    <i style="left:152px;top:220px;width:14px;height:1px;background:#17251B;"></i>
    <i style="left:190px;top:220px;width:14px;height:1px;background:#17251B;"></i>
  </div>
  <div class="floatcard" style="top:8px;">
    <div class="row" style="margin-top:0;">
      <div class="legend">
        <span><i style="background:#8FB27A"></i>群系</span>
        <span><i style="background:rgba(52,122,70,0.55)"></i>史莱姆</span>
      </div>
      <div class="toolbar" style="margin-left:auto;"><div class="iconbtn" style="width:26px;height:26px">+</div>
        <div class="iconbtn" style="width:26px;height:26px">−</div><div class="iconbtn" style="width:26px;height:26px">⌂</div></div></div>
  </div>
  <div class="floatcard" style="bottom:8px;">
    <div style="display:flex;align-items:center;gap:8px;">
      <div style="width:24px;height:24px;background:#1F4A32;color:#fff;display:flex;align-items:center;justify-content:center;font-size:11px;font-weight:700;flex:0 0 24px;">1</div>
      <div style="flex:1 1 auto;"><div style="font-size:11.5px;font-weight:700;">候选 #1 · 农场平均效率 1234 · 有效层 22/26 · 硫黄层 2</div>
        <div style="font-size:9.5px;color:#5F6F64;">挂机点 (1234, -21, -567) · 农场层 Y=-64~36（26 层）· 模拟距离 8</div></div>
      </div>
    <div class="legend" style="margin-top:8px;">
      <span><i style="background:#8FB27A"></i>群系</span>
      <span><i style="background:rgba(52,122,70,0.55)"></i>史莱姆区块</span>
      <span><i style="background:#1F4A32"></i>农场候选</span>
      <span><i style="border:1px dashed #1F4A32;background:none;"></i>AFK 范围</span></div>
  </div>
</div>
"""

# ---------- 8. 设置 ----------
S8 = """
<div class="appbar"><div><span class="title">设置</span></div><div class="actions"></div></div>
<div class="content scroll">
  <div class="card"><div class="card-title">内置缓存 <span class="badge green">已就绪</span></div>
    <div style="font-size:10.5px;color:#5F6F64;">范围 ±65,536 区块 · pack 版本 v1 · 校验通过</div>
    <div class="row" style="margin-top:8px;"><div class="btn" style="flex:1 1 0">重新校验</div>
      <div class="btn ghost" style="flex:1 1 0">查看补算数据</div></div>
    <div class="helper">缓存留在 APK 内，动态解压读取；补算瓦片存于应用内部存储。</div></div>
  <div class="card"><div class="card-title">关于</div>
    <div class="row" style="margin-top:0"><div class="label" style="width:70px;flex-basis:70px">版本</div><div style="font-size:11px;">0.1.0-alpha1</div></div>
    <div class="row"><div class="label" style="width:70px;flex-basis:70px">来源</div><div style="font-size:11px;">SlimeFinder (PillerBean)</div></div>
    <div class="row"><div class="label" style="width:70px;flex-basis:70px">许可证</div><div style="font-size:11px;">PolyForm Noncommercial 1.0.0</div></div>
    <div class="row"><div class="label" style="width:70px;flex-basis:70px">仓库</div><div style="font-size:11px;color:#2F6B45;">github.com/PillerBean/SlimeFinder-Android</div></div>
    <div class="row"><div class="label" style="width:70px;flex-basis:70px">版本支持</div><div style="font-size:11px;">基岩版 16 个版本组（1.0–26.66）</div></div>
    <div class="row"><div class="label" style="width:70px;flex-basis:70px">机制基线</div><div style="font-size:11px;">v3.16 多层农场（26/10 层）</div></div></div>
  <div class="card"><div class="card-title">维护</div>
    <div class="row" style="margin-top:0"><div class="btn" style="flex:1 1 0">清除补算数据</div></div></div>
  <div style="font-size:9px;color:#8A9A8F;text-align:center;padding:6px 0 10px;">源码公开 · 非商业使用 · 无导出功能 · 群系数据 cubiomes-bedrock (MIT)</div>
</div>
"""


# ---------- 9. 版本折叠列表（展开态） ----------
S9 = """
<div class="appbar"><div><span class="title">查找</span><span class="sub">版本折叠列表（展开态）</span></div>
  <div class="actions"><div class="iconbtn">?</div></div></div>
<div class="content scroll">
  <div class="card"><div class="card-title">世界种子 <span class="hint">64 位整数</span></div>
    <div class="row" style="margin-top:0"><div class="input mono">123456789</div><div class="btn">随机</div></div></div>
  <div class="card" style="padding-bottom:6px;">
    <div class="row" style="margin-top:0"><div class="label">游戏版本</div>
      <div class="input">26.60-26.66（最新）<span style="margin-left:auto;">▴</span></div></div>
    <div style="margin-top:8px;border-top:1px solid #E7EEE7;">
      <div class="row" style="margin-top:8px;justify-content:space-between;"><div style="font-size:12px;font-weight:700;">26.x</div><div style="font-size:11px;color:#2F6B45;">▾</div></div>
      <div class="list" style="margin-top:6px;">
        <div class="item" style="border-color:#2F6B45;background:#E8F1E9;"><div class="main"><div class="l1">26.60-26.66 <span class="badge green">最新</span></div><div class="l2">26.30+ 硫方怪；1.18+ 26 层</div></div><div class="go">✓</div></div>
        <div class="item"><div class="main"><div class="l1">26.40-26.50</div><div class="l2">硫方怪竞争、26 层</div></div><div class="go">选择</div></div>
        <div class="item"><div class="main"><div class="l1">26.30</div><div class="l2">首个正式版硫方怪竞争</div></div><div class="go">选择</div></div>
        <div class="item"><div class="main"><div class="l1">26.20 <span class="badge" style="border-color:#B7791F;color:#B7791F;">实验</span></div><div class="l2">无硫方怪竞争</div></div><div class="go">选择</div></div>
      </div>
      <div class="row" style="margin-top:8px;justify-content:space-between;border-top:1px solid #E7EEE7;padding-top:8px;"><div style="font-size:12px;font-weight:700;">1.21</div><div style="font-size:11px;color:#2F6B45;">▸</div></div>
      <div class="row" style="margin-top:8px;justify-content:space-between;"><div style="font-size:12px;font-weight:700;">1.20 / 1.19</div><div style="font-size:11px;color:#2F6B45;">▸</div></div>
      <div class="row" style="margin-top:8px;justify-content:space-between;"><div style="font-size:12px;font-weight:700;">1.18</div><div style="font-size:11px;color:#2F6B45;">▸</div></div>
      <div class="row" style="margin-top:8px;justify-content:space-between;"><div style="font-size:12px;font-weight:700;">旧版（1.0–1.17.30）<span class="badge">旧版</span></div><div style="font-size:11px;color:#2F6B45;">▸</div></div>
    </div>
    <div class="helper">版本决定层数（1.18+ 26 层 / 旧版 10 层）、三维群系、硫方怪与刷怪半径；史莱姆区块判定与版本无关。1.11.1–1.11.2、1.12–1.16.0 有史莱姆不刷风险。</div>
  </div>
</div>
"""

SCREENS = [
    ("01_splash", S1, None),
    ("02_search_pattern", S2, "s"),
    ("03_search_farm", S3, "s"),
    ("04_pattern_editor", S4, None),
    ("05_progress", S5, "s"),
    ("06_results", S6, "s"),
    ("07_map", S7, "m"),
    ("08_settings", S8, "g"),
    ("09_version_list", S9, "s"),
]


def main():
    chrome = sys.argv[1] if len(sys.argv) > 1 else r"C:\Program Files\Google\Chrome\Application\chrome.exe"
    if not os.path.exists(chrome):
        sys.exit(f"Chrome not found: {chrome}")
    for name, body, active in SCREENS:
        html_path = page(name, body, active)
        png = os.path.join(OUT, f"wire_{name}.png")
        subprocess.run([
            chrome, "--headless=new", "--disable-gpu", "--hide-scrollbars",
            "--force-device-scale-factor=3", "--window-size=360,640",
            f"--screenshot={png}", "file:///" + html_path.replace("\\", "/"),
        ], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        print("rendered", os.path.basename(png))
    print("done")


if __name__ == "__main__":
    main()
