import React from 'react';
import ReactDOM from 'react-dom/client';
import { BrowserRouter } from 'react-router-dom';
import { QueryClientProvider } from '@tanstack/react-query';
import { App as AntdApp, ConfigProvider } from 'antd';
import 'antd/dist/reset.css';
import './styles/picker-mobile.css';
import zhCN from 'antd/locale/zh_CN';
import dayjs from 'dayjs';
// dayjs 语言包：DatePicker 面板的月份/星期名取自 dayjs locale，缺了会回退英文（如 "Nov"）
import 'dayjs/locale/zh-cn';
import App from './App';
import { queryClient } from './query';

dayjs.locale('zh-cn');

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <ConfigProvider
      locale={zhCN}
      theme={{
        token: {
          colorPrimary: '#1677ff',
          borderRadius: 8,
        },
        components: {
          // 表单项间距收紧（默认 24 → 16）
          Form: { itemMarginBottom: 16 },
        },
      }}
    >
      <AntdApp>
        <QueryClientProvider client={queryClient}>
          <BrowserRouter>
            <App />
          </BrowserRouter>
        </QueryClientProvider>
      </AntdApp>
    </ConfigProvider>
  </React.StrictMode>,
);
