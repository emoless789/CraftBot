import * as React from "react"
import { Dialog as DialogPrimitive, Tooltip as TooltipPrimitive } from "radix-ui"
import { PanelLeft, type LucideIcon } from "lucide-react"
import { AnimatePresence, motion } from "motion/react"

import { EASE_OUT, SPRING_POP, SPRING_SOFT } from "@/lib/motion"
import { cn } from "@/lib/utils"
import { Button } from "@/components/ui/button"
import { TooltipContent, TooltipTrigger } from "@/components/ui/tooltip"

/** 桌面端折叠状态存在 localStorage（与 shadcn sidebar 的 cookie 对应）。 */
const STORAGE_KEY = "craftbot-sidebar"
const MOBILE_QUERY = "(max-width: 767px)"

type SidebarState = "expanded" | "collapsed"

interface SidebarContextValue {
  state: SidebarState
  open: boolean
  setOpen: (open: boolean) => void
  openMobile: boolean
  setOpenMobile: (open: boolean) => void
  isMobile: boolean
  toggleSidebar: () => void
}

const SidebarContext = React.createContext<SidebarContextValue | null>(null)

export function useSidebar(): SidebarContextValue {
  const context = React.useContext(SidebarContext)
  if (!context) throw new Error("useSidebar must be used within a SidebarProvider")
  return context
}

function readStoredOpen(): boolean {
  try {
    return localStorage.getItem(STORAGE_KEY) !== "collapsed"
  } catch {
    return true
  }
}

function useIsMobile(): boolean {
  const [isMobile, setIsMobile] = React.useState(() => window.matchMedia(MOBILE_QUERY).matches)
  React.useEffect(() => {
    const query = window.matchMedia(MOBILE_QUERY)
    const onChange = () => setIsMobile(query.matches)
    query.addEventListener("change", onChange)
    return () => query.removeEventListener("change", onChange)
  }, [])
  return isMobile
}

export function SidebarProvider({ children }: { children: React.ReactNode }) {
  const isMobile = useIsMobile()
  const [open, setOpenState] = React.useState(readStoredOpen)
  const [openMobile, setOpenMobile] = React.useState(false)

  const setOpen = React.useCallback((next: boolean) => {
    setOpenState(next)
    try {
      localStorage.setItem(STORAGE_KEY, next ? "expanded" : "collapsed")
    } catch {
      // 忽略存储失败
    }
  }, [])

  const toggleSidebar = React.useCallback(() => {
    if (isMobile) setOpenMobile((current) => !current)
    else setOpen(!open)
  }, [isMobile, open, setOpen])

  // 从移动端宽度切回桌面端时关掉抽屉，避免残留打开状态
  React.useEffect(() => {
    if (!isMobile) setOpenMobile(false)
  }, [isMobile])

  // Ctrl/Cmd+B 切换侧边栏（与 shadcn sidebar 一致）
  React.useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "b" && (event.metaKey || event.ctrlKey)) {
        event.preventDefault()
        toggleSidebar()
      }
    }
    window.addEventListener("keydown", onKeyDown)
    return () => window.removeEventListener("keydown", onKeyDown)
  }, [toggleSidebar])

  const value = React.useMemo<SidebarContextValue>(
    () => ({
      state: open ? "expanded" : "collapsed",
      open,
      setOpen,
      openMobile,
      setOpenMobile,
      isMobile,
      toggleSidebar,
    }),
    [open, setOpen, openMobile, isMobile, toggleSidebar],
  )

  return (
    <SidebarContext.Provider value={value}>
      <div data-slot="sidebar-wrapper" className="flex min-h-dvh w-full bg-background">
        {children}
      </div>
    </SidebarContext.Provider>
  )
}

export function Sidebar({
  label,
  className,
  children,
}: {
  /** 移动端抽屉的无障碍标题 */
  label: string
  className?: string
  children: React.ReactNode
}) {
  const { isMobile, openMobile, setOpenMobile, state } = useSidebar()

  if (isMobile) {
    return (
      <DialogPrimitive.Root open={openMobile} onOpenChange={setOpenMobile}>
        <AnimatePresence>
          {openMobile && (
            <DialogPrimitive.Portal forceMount>
              <DialogPrimitive.Overlay asChild forceMount>
                <motion.div
                  className="fixed inset-0 z-50 bg-black/50"
                  initial={{ opacity: 0 }}
                  animate={{ opacity: 1 }}
                  exit={{ opacity: 0 }}
                  transition={{ duration: 0.18, ease: EASE_OUT }}
                />
              </DialogPrimitive.Overlay>
              <DialogPrimitive.Content asChild forceMount aria-describedby={undefined}>
                <motion.div
                  className="fixed inset-y-0 left-0 z-50 flex h-full w-[278px] max-w-[86vw] flex-col border-r border-sidebar-border bg-sidebar text-sidebar-foreground shadow-lg outline-none"
                  initial={{ x: "-100%" }}
                  animate={{ x: 0 }}
                  exit={{ x: "-100%" }}
                  transition={SPRING_POP}
                >
                  <DialogPrimitive.Title className="sr-only">{label}</DialogPrimitive.Title>
                  {children}
                </motion.div>
              </DialogPrimitive.Content>
            </DialogPrimitive.Portal>
          )}
        </AnimatePresence>
      </DialogPrimitive.Root>
    )
  }

  return (
    <aside
      data-slot="sidebar"
      data-state={state}
      className={cn(
        "sticky top-0 z-20 flex h-dvh w-[244px] shrink-0 flex-col border-r border-sidebar-border bg-sidebar text-sidebar-foreground transition-[width] duration-300 ease-spring",
        state === "collapsed" && "w-16",
        className,
      )}
    >
      {children}
    </aside>
  )
}

export function SidebarTrigger({ label, className }: { label: string; className?: string }) {
  const { toggleSidebar, open } = useSidebar()
  return (
    <Button
      type="button"
      variant="ghost"
      size="sm"
      square
      onClick={toggleSidebar}
      aria-label={label}
      title={label}
      className={className}
    >
      <motion.span
        className="flex items-center justify-center"
        animate={{ rotate: open ? 0 : 180 }}
        transition={SPRING_SOFT}
      >
        <PanelLeft />
      </motion.span>
    </Button>
  )
}

export function SidebarInset({ className, ...props }: React.ComponentProps<"div">) {
  return (
    <div
      data-slot="sidebar-inset"
      className={cn("flex min-h-dvh min-w-0 flex-1 flex-col", className)}
      {...props}
    />
  )
}

export function SidebarHeader({ className, ...props }: React.ComponentProps<"div">) {
  return (
    <div data-slot="sidebar-header" className={cn("flex flex-col gap-2 px-3 pt-4 pb-1", className)} {...props} />
  )
}

export function SidebarContent({ className, ...props }: React.ComponentProps<"div">) {
  return (
    <div
      data-slot="sidebar-content"
      className={cn("flex min-h-0 flex-1 flex-col gap-4 overflow-auto px-3 py-2", className)}
      {...props}
    />
  )
}

export function SidebarFooter({ className, ...props }: React.ComponentProps<"div">) {
  return (
    <div
      data-slot="sidebar-footer"
      className={cn("flex flex-col gap-2 border-t border-sidebar-border px-3 py-3", className)}
      {...props}
    />
  )
}

export function SidebarGroup({ className, ...props }: React.ComponentProps<"div">) {
  return (
    <div
      data-slot="sidebar-group"
      className={cn("flex w-full min-w-0 flex-col gap-0.5", className)}
      {...props}
    />
  )
}

export function SidebarGroupLabel({ className, ...props }: React.ComponentProps<"div">) {
  const { state, isMobile } = useSidebar()
  const collapsed = state === "collapsed" && !isMobile
  if (collapsed) {
    return <div aria-hidden className="mx-1.5 my-1.5 h-px bg-sidebar-border" />
  }
  return (
    <div
      data-slot="sidebar-group-label"
      className={cn(
        "flex h-7 shrink-0 items-center px-2.5 text-[12px] font-medium text-secondary-foreground",
        className,
      )}
      {...props}
    />
  )
}

export function SidebarGroupContent({ className, ...props }: React.ComponentProps<"div">) {
  return <div data-slot="sidebar-group-content" className={cn("w-full text-sm", className)} {...props} />
}

export function SidebarMenu({ className, ...props }: React.ComponentProps<"ul">) {
  return <ul data-slot="sidebar-menu" className={cn("m-0 flex w-full min-w-0 list-none flex-col gap-0.5 p-0", className)} {...props} />
}

export function SidebarMenuItem({ className, ...props }: React.ComponentProps<"li">) {
  return <li data-slot="sidebar-menu-item" className={cn("group/menu-item relative", className)} {...props} />
}

/**
 * 侧边导航项：激活态是白底浮起的胶囊（深色为次级灰 + 细描边），图标放大并转为 brand-strong，
 * 与参考稿的侧栏一致；黑白主色只留给开关、步骤与按钮。
 */
export function SidebarMenuButton({
  icon: Icon,
  active = false,
  onClick,
  children,
  className,
}: {
  icon?: LucideIcon
  active?: boolean
  onClick?: () => void
  children: React.ReactNode
  className?: string
}) {
  const { state, isMobile } = useSidebar()
  const collapsed = state === "collapsed" && !isMobile

  const button = (
    <button
      type="button"
      data-active={active || undefined}
      aria-current={active ? "page" : undefined}
      onClick={onClick}
      className={cn(
        "group relative isolate flex min-h-9 w-full cursor-pointer items-center gap-2.5 overflow-hidden rounded-md px-2.5 py-2 text-left text-sm font-medium text-secondary-foreground outline-none transition-colors duration-200 ease-out hover:text-foreground focus-visible:ring-2 focus-visible:ring-sidebar-ring/35 [&>svg]:relative [&>svg]:z-10 [&>svg]:size-4 [&>svg]:shrink-0 [&>svg]:text-muted-foreground [&>svg]:transition-transform [&>svg]:duration-300",
        active && "text-foreground [&>svg]:scale-110 [&>svg]:text-brand-strong",
        "active:[&>svg]:scale-90",
        collapsed && "justify-center px-0",
        className,
      )}
    >
      {active && (
        <motion.span
          layoutId="sidebar-active"
          aria-hidden
          className="absolute inset-0 -z-10 rounded-md bg-card shadow-xs dark:bg-secondary dark:ring-1 dark:ring-white/10"
          transition={SPRING_SOFT}
        />
      )}
      {Icon && <Icon />}
      {collapsed ? (
        <span className="sr-only">{children}</span>
      ) : (
        <span className="relative z-10 truncate">{children}</span>
      )}
    </button>
  )

  if (!collapsed) return button

  return (
    <TooltipPrimitive.Root>
      <TooltipTrigger asChild>{button}</TooltipTrigger>
      <TooltipContent side="right" align="center">
        {children}
      </TooltipContent>
    </TooltipPrimitive.Root>
  )
}
