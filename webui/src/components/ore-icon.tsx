import { useState } from "react"

import { OreGem } from "@/components/ore-gem"
import { cn } from "@/lib/utils"

/**
 * 矿石图标：由模组在游戏内用原版物品渲染管线渲染的方块物品图标
 * （GET /api/ore-icons/<id>.png，见 OreIconRenderer）。加载失败时退回颜色圆点。
 */
export function OreIcon({ id, className }: { id: string; className?: string }) {
  const [failed, setFailed] = useState(false)
  if (failed) return <OreGem id={id} className={className} />
  return (
    <img
      src={`/api/ore-icons/${encodeURIComponent(id)}.png`}
      alt=""
      aria-hidden
      draggable={false}
      onError={() => setFailed(true)}
      className={cn("size-5 shrink-0", className)}
    />
  )
}
