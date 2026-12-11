import React from 'react';
import { createRoot } from 'react-dom/client';
import { ConfigProvider, App as AntApp } from 'antd';
import trTR from 'antd/locale/tr_TR';
import 'antd/dist/reset.css';
import './styles.css';
import Dashboard from './App';

createRoot(document.getElementById('root')).render(
  <ConfigProvider locale={trTR} theme={{ token: { colorPrimary: '#167a6f', borderRadius: 10,
    fontFamily: "Inter, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif", colorText: '#172c3c' } }}>
    <AntApp><Dashboard /></AntApp>
  </ConfigProvider>
);
