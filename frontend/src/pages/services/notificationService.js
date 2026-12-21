import { edupathApiClient } from "../../config/apiConfig";

const notificationService = {
  // Get all notifications (edupath-service)
  getNotifications: async () => {
    try {
      const response = await edupathApiClient.get("/api/notifications");
      return response.data;
    } catch (error) {
      console.error("Error fetching notifications:", error);
      throw error;
    }
  },

  // Get notifications for a specific user (edupath-service)
  getNotificationsForUser: async (userId, role) => {
    try {
      const response = await edupathApiClient.get(`/api/notifications/user/${userId}`, {
        params: role ? { role } : undefined,
      });
      return response.data;
    } catch (error) {
      console.error("Error fetching user notifications:", error);
      throw error;
    }
  },

  // Get a notification by ID (Note: GET /api/notifications/{id} is not yet implemented on edupath-service)
  getNotificationById: async (id) => {
    try {
      const response = await edupathApiClient.get(`/api/notifications/${id}`);
      return response.data;
    } catch (error) {
      console.error("Error fetching notification:", error);
      throw error;
    }
  },

  // Create a notification (edupath-service)
  createNotification: async (notificationData) => {
    try {
      const response = await edupathApiClient.post(
        "/api/notifications",
        notificationData
      );
      return response.data;
    } catch (error) {
      console.error("Error creating notification:", error);
      throw error;
    }
  },

  // Mark notification as read (Note: PUT /api/notifications/{id}/read is not yet implemented on edupath-service)
  markAsRead: async (id) => {
    try {
      const response = await edupathApiClient.put(
        `/api/notifications/${id}/read`
      );
      return response.data;
    } catch (error) {
      console.error("Error updating notification:", error);
      throw error;
    }
  },

  // Delete notification (edupath-service)
  deleteNotification: async (id) => {
    try {
      const response = await edupathApiClient.delete(
        `/api/notifications/${id}`
      );
      return response.data;
    } catch (error) {
      console.error("Error deleting notification:", error);
      throw error;
    }
  },
};

export default notificationService;