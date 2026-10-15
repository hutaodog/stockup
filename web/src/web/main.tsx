import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { loadIcons } from './icons'
import './styles.css'

// 先把方块贴图清单（public/icons/index.json）读进来再渲染，避免首帧全部落到色块兜底上
void loadIcons().finally(() => {
  const el = document.getElementById('root')
  if (el) {
    createRoot(el).render(
      <StrictMode>
        <App />
      </StrictMode>
    )
  }
})
