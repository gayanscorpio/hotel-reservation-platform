import { Route, Routes } from 'react-router-dom';
import RequireAuth from './auth/RequireAuth';
import ErrorBoundary from './components/ErrorBoundary';
import Footer from './components/Footer';
import Header from './components/Header';
import BookingPage from './pages/BookingPage';
import Home from './pages/Home';
import HotelPage from './pages/HotelPage';
import Login from './pages/Login';
import MyBookings from './pages/MyBookings';
import NotFound from './pages/NotFound';
import Support from './pages/Support';

export default function App() {
  return (
    <div className="app">
      <Header />
      <main>
        <ErrorBoundary>
          <Routes>
            <Route path="/" element={<Home />} />
            <Route path="/hotels/:id" element={<HotelPage />} />
            <Route path="/login" element={<Login />} />
            <Route path="/bookings" element={<RequireAuth><MyBookings /></RequireAuth>} />
            <Route path="/bookings/:ref" element={<RequireAuth><BookingPage /></RequireAuth>} />
            <Route path="/support" element={<RequireAuth roles={['SUPPORT', 'ADMIN']}><Support /></RequireAuth>} />
            <Route path="*" element={<NotFound />} />
          </Routes>
        </ErrorBoundary>
      </main>
      <Footer />
    </div>
  );
}
