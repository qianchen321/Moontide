# 更新日志

## 0.1.1 · 2026-12-15

- Craft Tide Tables with one Heart of the Sea and one book. Right-click to see the next high and low tides and an eight-day forecast for the Overworld.
- All `/moontide` commands now require permission level 2, including `status` and the new `forecast` command.
- In the Overworld, planting sugar cane, cactus or vanilla crops can no longer replace water or tidal water.
- Beach hollows fill gradually once the tide reaches the rim. At cliffs, vanilla water falls instead of crossing the gap and can leave a source at the foot of the fall.
- Pools and channels use vanilla water. Opening a wall or digging out the floor lets water flow through, even after ebb. `/moontide low` drains pools and waterfall sources placed by MoonTide before uninstalling.

## 0.1.0 · 2026-12-13

- 主世界每天两涨两退；满月和新月最高潮位为 16 档，上弦和下弦为 8 档，其余月相为 12 档。进入世界后按当前月相和时间自动起潮。
- 潮水沿岸漫入、退回，支持游泳和行船；默认只影响超过 100,000 格的连通露天水面。
- 可见区块逐档同步涨落，并优先更新航线前方的已加载区块，减少跨区块行船时的水位差。
- 提供手动潮位控制和状态查询；新增中英文使用指南和月相潮线对照表。
