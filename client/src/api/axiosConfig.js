import axios from 'axios';
import { toast } from 'react-toastify';
import { clearCachedUser } from '../utils/authUserCache';

export const getBackendOrigin = () => {
    if (typeof window === 'undefined') return '';
    return window.location.origin;
};

export const getApiBaseUrl = () => '/api';

const api = axios.create({
    baseURL: getApiBaseUrl(),
    withCredentials: true,
    headers: {
        'Content-Type': 'application/json',
    }
});

api.interceptors.response.use(
    (response) => response,
    (error) => {
        const { response } = error;

        if (!response) {
            toast.error(
                'Cannot reach the backend server. Please check the application connection.',
                { toastId: 'backend-unreachable' }
            );
            return Promise.reject(error);
        }

        if (response.status === 401) {
            if (
                !window.location.pathname.includes('/login') &&
                !window.location.pathname.includes('/register')
            ) {
                clearCachedUser();
                localStorage.removeItem('lastActive');
                window.location.href = '/login';
            }
        }

        if (response.status === 403) {
            toast.error('You do not have permission to perform this action.');
        }

        return Promise.reject(error);
    }
);

export const deleteContract = async (id) => {
    return await api.delete(`/contracts/${id}`);
};

export default api;