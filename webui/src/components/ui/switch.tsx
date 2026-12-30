import * as React from "react"
import { Switch as SwitchPrimitive } from "radix-ui"

import { cn } from "@/lib/utils"

/** 开关：选中态使用黑白主色（浅色近黑 / 深色近白），未选中为低对比灰。 */
function Switch({ className, ...props }: React.ComponentProps<typeof SwitchPrimitive.Root>) {
  return (
    <SwitchPrimitive.Root
      data-slot="switch"
      className={cn(
        "peer inline-flex h-[18px] w-8 shrink-0 cursor-pointer items-center rounded-full border border-transparent outline-none transition-colors duration-200",
        "focus-visible:ring-2 focus-visible:ring-ring/35",
        "disabled:cursor-not-allowed disabled:opacity-50",
        "data-[state=checked]:bg-primary data-[state=unchecked]:bg-muted-foreground/35",
        className,
      )}
      {...props}
    >
      <SwitchPrimitive.Thumb
        data-slot="switch-thumb"
        className={cn(
          "pointer-events-none block size-3.5 rounded-full bg-white shadow-sm transition-[translate,background-color] duration-200 ease-[cubic-bezier(0.22,1,0.36,1)]",
          "data-[state=checked]:translate-x-[15px] data-[state=checked]:bg-background data-[state=unchecked]:translate-x-px",
        )}
      />
    </SwitchPrimitive.Root>
  )
}

export { Switch }
