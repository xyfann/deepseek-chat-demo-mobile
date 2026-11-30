import { createRoot } from 'react-dom/client'
import { App } from './app/App.js'
import { setupTheme } from './app/theme.js'
import './app/theme.css'
import './app/global.css'

// KaTeX 不再在启动时预加载：只有出现公式的 Markdown 才会用到，
// 提前加载会白白占用首屏带宽与主线程解析（MathFormula 内部会按需加载）。
setupTheme()

createRoot(document.getElementById('root') as HTMLElement).render(<App />)